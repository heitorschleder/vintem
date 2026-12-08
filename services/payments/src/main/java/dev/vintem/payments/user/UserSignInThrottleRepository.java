package dev.vintem.payments.user;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Failed sign-ins per e-mail address hash; see {@link SessionService}. */
@Repository
public class UserSignInThrottleRepository {

    private final JdbcClient jdbc;

    public UserSignInThrottleRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * When the address is locked out, until when. Creates the address's row if it has none yet and
     * locks it for the rest of the transaction, so every sign-in for one address waits for the one
     * before it, including the first ones. Locking only an existing row would let a burst on a fresh
     * address run all its password checks at once.
     */
    public Optional<Instant> lockedUntil(String emailHash) {
        jdbc.sql("""
                        INSERT INTO user_sign_in_throttle (email_hash, failed_sign_ins) VALUES (:hash, 0)
                        ON CONFLICT (email_hash) DO NOTHING
                        """)
                .param("hash", emailHash)
                .update();
        return jdbc.sql("SELECT locked_until FROM user_sign_in_throttle WHERE email_hash = :hash FOR UPDATE")
                .param("hash", emailHash)
                .query((rs, row) -> Optional.ofNullable(rs.getTimestamp("locked_until")).map(Timestamp::toInstant))
                .optional()
                .flatMap(locked -> locked);
    }

    /**
     * Counts one more failure at {@code now}; the {@code max}-th in a row locks the address until
     * {@code lockUntil}.
     */
    public void recordFailure(String emailHash, int max, Instant lockUntil, Instant now) {
        jdbc.sql("""
                        INSERT INTO user_sign_in_throttle AS t (email_hash, failed_sign_ins, locked_until, last_failed_at)
                        VALUES (:hash, 1, NULL, :now)
                        ON CONFLICT (email_hash) DO UPDATE SET
                            last_failed_at = :now,
                            failed_sign_ins = CASE WHEN t.failed_sign_ins + 1 >= :max THEN 0 ELSE t.failed_sign_ins + 1 END,
                            locked_until = CASE WHEN t.failed_sign_ins + 1 >= :max THEN CAST(:lockUntil AS TIMESTAMPTZ) ELSE NULL END
                        """)
                .param("hash", emailHash)
                .param("max", max)
                .param("lockUntil", Timestamp.from(lockUntil))
                .param("now", Timestamp.from(now))
                .update();
    }

    /** Clears the failures but keeps the row, which the next sign-ins for the address lock on. */
    public void reset(String emailHash) {
        jdbc.sql("UPDATE user_sign_in_throttle SET failed_sign_ins = 0, locked_until = NULL WHERE email_hash = :hash")
                .param("hash", emailHash)
                .update();
    }

    /**
     * Deletes up to {@code batch} rows that are not locked at {@code now} and have had no failure since
     * {@code failedBefore}. A row held by a sign-in in progress is re-checked once that sign-in commits, so a
     * failure it records keeps the row.
     */
    public int deleteIdle(Instant now, Instant failedBefore, int batch) {
        return jdbc.sql("""
                        DELETE FROM user_sign_in_throttle WHERE email_hash IN (
                            SELECT email_hash FROM user_sign_in_throttle
                            WHERE (locked_until IS NULL OR locked_until <= :now)
                              AND (last_failed_at IS NULL OR last_failed_at < :failedBefore)
                            LIMIT :batch)
                          AND (locked_until IS NULL OR locked_until <= :now)
                          AND (last_failed_at IS NULL OR last_failed_at < :failedBefore)
                        """)
                .param("now", Timestamp.from(now))
                .param("failedBefore", Timestamp.from(failedBefore))
                .param("batch", batch)
                .update();
    }
}
