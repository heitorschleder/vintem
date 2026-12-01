package dev.vintem.wallet.session;

import static org.assertj.core.api.Assertions.assertThat;

import dev.vintem.wallet.WalletTestBase;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

/** Throttle rows that are unlocked and have had no failure for 24 h are deleted; the rest stay. */
// A small batch makes the cleanup go through more than one DELETE when other tests left rows behind.
@TestPropertySource(properties = "vintem.wallet.throttle-retention.batch-size=2")
class SignInThrottleCleanupTest extends WalletTestBase {

    record Row(int failedSignIns, Instant lockedUntil, Instant lastFailedAt) {}

    @Autowired
    SignInThrottleCleanup cleanup;

    @Autowired
    SignInThrottleRepository throttle;

    @Autowired
    TransactionTemplate tx;

    @Test
    void aFailureRecordsWhenItHappened() {
        TestHolder holder = newHolder("Failure Time Holder", 0);
        Instant before = clock.instant();

        api().signIn(holder.document(), "wrong");

        assertThat(row(holder.document()).orElseThrow().lastFailedAt()).isBetween(before, clock.instant());
    }

    @Test
    void aRowWhoseLastFailureIsOlderThanTheRetentionIsDeleted() {
        TestHolder holder = newHolder("Old Failure Holder", 0);
        api().signIn(holder.document(), "wrong");

        clock.advance(Duration.ofHours(25));
        int deleted = cleanup.prune();

        assertThat(deleted).isPositive();
        assertThat(row(holder.document())).isEmpty();
    }

    @Test
    void aRowWithARecentFailureIsKeptWithItsCount() {
        TestHolder holder = newHolder("Recent Failure Holder", 0);
        api().signIn(holder.document(), "wrong");

        clock.advance(Duration.ofHours(23));
        cleanup.prune();

        assertThat(row(holder.document()).orElseThrow().failedSignIns()).isEqualTo(1);
    }

    @Test
    void aLockedRowIsKeptUntilTheLockAndTheRetentionHaveBothPassed() {
        TestHolder holder = newHolder("Long Lock Holder", 0);
        for (int i = 0; i < 5; i++) {
            api().signIn(holder.document(), "wrong");
        }
        jdbc.sql("UPDATE sign_in_throttle SET locked_until = :until WHERE document_hash = :hash")
                .param("until", Timestamp.from(clock.instant().plus(Duration.ofHours(48))))
                .param("hash", SessionTokens.hash(holder.document()))
                .update();

        clock.advance(Duration.ofHours(25));
        cleanup.prune();
        assertThat(row(holder.document())).isPresent();

        clock.advance(Duration.ofHours(25));
        cleanup.prune();
        assertThat(row(holder.document())).isEmpty();
    }

    @Test
    void aRowLeftOnlyBySuccessfulSignInsIsDeletedAndSignInStillWorks() {
        TestHolder holder = newHolder("Clean Row Holder", 0);
        assertThat(api().signIn(holder.document(), PASSWORD).getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(row(holder.document())).isPresent();

        clock.advance(Duration.ofMinutes(1));
        cleanup.prune();

        assertThat(row(holder.document())).isEmpty();
        assertThat(api().signIn(holder.document(), PASSWORD).getStatusCode()).isEqualTo(HttpStatus.CREATED);
    }

    @Test
    void aFailureRecordedWhileTheCleanupWaitsOnTheRowKeepsTheRow() throws Exception {
        TestHolder holder = newHolder("Racing Cleanup Holder", 0);
        assertThat(api().signIn(holder.document(), PASSWORD).getStatusCode()).isEqualTo(HttpStatus.CREATED);
        String hash = SessionTokens.hash(holder.document());
        clock.advance(Duration.ofHours(25));

        try (var pool = Executors.newSingleThreadExecutor()) {
            tx.executeWithoutResult(status -> {
                throttle.lockedUntil(hash);
                // Read pg_stat_activity once before the cleanup starts, as a slow runner does when its first
                // poll wins the race: Postgres keeps that snapshot until the transaction ends.
                jdbc.sql("SELECT count(*) FROM pg_stat_activity").query(Integer.class).single();
                Future<Integer> pruning = pool.submit(cleanup::prune);
                awaitBlockedDelete();
                throttle.recordFailure(hash, 5, clock.instant().plus(Duration.ofMinutes(15)), clock.instant());
                assertThat(pruning).isNotDone();
            });
        }

        assertThat(row(holder.document()).orElseThrow().failedSignIns()).isEqualTo(1);
    }

    /**
     * Waits until another session's DELETE on sign_in_throttle is waiting for a row lock. The caller polls from
     * inside its own transaction, where Postgres would keep answering from the first snapshot of
     * pg_stat_activity, so every poll clears that snapshot first.
     */
    private void awaitBlockedDelete() {
        Instant deadline = Instant.now().plusSeconds(10);
        while (blockedDeletes() == 0) {
            if (Instant.now().isAfter(deadline)) {
                throw new AssertionError("the cleanup never waited on the locked row");
            }
            Thread.onSpinWait();
        }
    }

    private int blockedDeletes() {
        jdbc.sql("SELECT pg_stat_clear_snapshot()").query().listOfRows();
        return jdbc.sql("""
                        SELECT count(*) FROM pg_stat_activity
                        WHERE wait_event_type = 'Lock' AND query LIKE 'DELETE FROM sign_in_throttle%'
                        """).query(Integer.class).single();
    }

    private Optional<Row> row(String document) {
        return jdbc.sql("SELECT failed_sign_ins, locked_until, last_failed_at FROM sign_in_throttle WHERE document_hash = :hash")
                .param("hash", SessionTokens.hash(document))
                .query((rs, n) -> new Row(rs.getInt("failed_sign_ins"),
                        Optional.ofNullable(rs.getTimestamp("locked_until")).map(Timestamp::toInstant).orElse(null),
                        Optional.ofNullable(rs.getTimestamp("last_failed_at")).map(Timestamp::toInstant).orElse(null)))
                .optional();
    }
}
