package dev.vintem.payments.retention;

import static dev.vintem.payments.PaymentsApi.cardRequest;
import static dev.vintem.payments.PaymentsApi.key;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import dev.vintem.payments.MutableClock;
import dev.vintem.payments.PaymentsApi;
import dev.vintem.payments.PaymentsTestBase;
import dev.vintem.payments.card.SandboxCards;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestPropertySource;

/**
 * Finished idempotency keys and published outbox rows go after 24 h; pending keys and unpublished rows stay.
 * Moving the clock 25 h ahead makes a prune delete every finished key and published row in the shared
 * database, other tests' too. That is safe because test classes run one at a time and each uses fresh keys.
 */
// A small batch makes every test go through more than one DELETE.
@TestPropertySource(properties = "vintem.payments.retention.batch-size=2")
class RetentionJobTest extends PaymentsTestBase {

    @Autowired
    TestRestTemplate http;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    MutableClock clock;

    @Autowired
    RetentionJob retention;

    PaymentsApi api;

    @BeforeEach
    void setUp() {
        api = new PaymentsApi(http);
    }

    @AfterEach
    void cleanUp() {
        clock.reset();
        // Test rows on a made-up topic must not reach the relay that other tests drain.
        jdbc.sql("DELETE FROM outbox_message WHERE topic = 'retention-test'").update();
        jdbc.sql("DELETE FROM idempotency_record WHERE key LIKE 'pending-%'").update();
    }

    @Test
    void finishedKeyOlderThanRetentionIsDeletedAndARetryIsNew() {
        String key = key();
        String firstId = createCard(key);

        clock.advance(Duration.ofHours(25));
        RetentionJob.Result result = retention.prune();

        assertThat(result.idempotencyRecords()).isPositive();
        assertThat(recordExists(key)).isFalse();
        ResponseEntity<JsonNode> retry = api.post("/payments/card", key, cardRequest(1500, SandboxCards.APPROVED));
        assertThat(retry.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(retry.getBody().get("id").asText()).isNotEqualTo(firstId);
    }

    @Test
    void finishedKeyYoungerThanRetentionIsKept() {
        String key = key();
        String firstId = createCard(key);

        clock.advance(Duration.ofHours(23));
        retention.prune();

        assertThat(recordExists(key)).isTrue();
        ResponseEntity<JsonNode> replay = api.post("/payments/card", key, cardRequest(1500, SandboxCards.APPROVED));
        assertThat(replay.getBody().get("id").asText()).isEqualTo(firstId);
    }

    @Test
    void retentionCountsFromCompletionNotFromTheClaim() {
        // A key claimed long ago whose operation only finished now (ledger down for days, then resumed).
        String key = key();
        String firstId = createCard(key);
        jdbc.sql("UPDATE idempotency_record SET created_at = now() - interval '30 days' WHERE key = :key")
                .param("key", key)
                .update();

        retention.prune();

        assertThat(recordExists(key)).isTrue();
        ResponseEntity<JsonNode> replay = api.post("/payments/card", key, cardRequest(1500, SandboxCards.APPROVED));
        assertThat(replay.getBody().get("id").asText()).isEqualTo(firstId);
    }

    @Test
    void pendingKeyIsKeptAtAnyAge() {
        String key = "pending-" + UUID.randomUUID();
        jdbc.sql("""
                        INSERT INTO idempotency_record (merchant_id, key, request_hash, status, created_at)
                        VALUES (:merchant, :key, 'hash', 'IN_PROGRESS', now() - interval '30 days')
                        """)
                .param("merchant", SAMPLE_MERCHANT_ID)
                .param("key", key)
                .update();

        retention.prune();

        assertThat(recordExists(key)).isTrue();
    }

    @Test
    void publishedOutboxRowsOlderThanRetentionAreDeletedAndUnpublishedOnesKept() {
        Instant now = clock.instant();
        UUID old = outboxRow(now.minus(Duration.ofDays(2)), now.minus(Duration.ofHours(25)));
        UUID recent = outboxRow(now.minus(Duration.ofHours(2)), now.minus(Duration.ofHours(1)));
        UUID unpublished = outboxRow(now.minus(Duration.ofDays(30)), null);

        retention.prune();

        assertThat(outboxIds()).doesNotContain(old).contains(recent, unpublished);
    }

    @Test
    void aBacklogLargerThanOneBatchIsDeletedInOneRun() {
        Instant longAgo = clock.instant().minus(Duration.ofDays(3));
        List<UUID> old = List.of(outboxRow(longAgo, longAgo), outboxRow(longAgo, longAgo), outboxRow(longAgo, longAgo),
                outboxRow(longAgo, longAgo), outboxRow(longAgo, longAgo));

        RetentionJob.Result result = retention.prune();

        assertThat(result.outboxMessages()).isGreaterThanOrEqualTo(old.size());
        assertThat(outboxIds()).doesNotContainAnyElementsOf(old);
    }

    private String createCard(String key) {
        ResponseEntity<JsonNode> response = api.post("/payments/card", key, cardRequest(1500, SandboxCards.APPROVED));
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        return response.getBody().get("id").asText();
    }

    private boolean recordExists(String key) {
        return jdbc.sql("SELECT count(*) FROM idempotency_record WHERE key = :key").param("key", key)
                .query(Integer.class).single() > 0;
    }

    private UUID outboxRow(Instant createdAt, Instant publishedAt) {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                        INSERT INTO outbox_message (message_id, topic, message_key, type, payload, created_at, published_at)
                        VALUES (:id, 'retention-test', 'k', 'test', '{}', :created, :published)
                        """)
                .param("id", id)
                .param("created", Timestamp.from(createdAt))
                .param("published", publishedAt == null ? null : Timestamp.from(publishedAt))
                .update();
        return id;
    }

    private List<UUID> outboxIds() {
        return jdbc.sql("SELECT message_id FROM outbox_message").query(UUID.class).list();
    }
}
