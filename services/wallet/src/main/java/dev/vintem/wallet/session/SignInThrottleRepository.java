package dev.vintem.wallet.session;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Failed sign-ins per document hash; see {@link SessionService}. */
@Repository
public class SignInThrottleRepository {

    private final JdbcClient jdbc;

    public SignInThrottleRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * When the document is locked out, until when. Creates the document's row if it has none yet and
     * locks it for the rest of the transaction, so every sign-in for one document waits for the one
     * before it, including the first ones. Locking only an existing row would let a burst on a fresh
     * document run all its password checks at once.
     */
    public Optional<Instant> lockedUntil(String documentHash) {
        jdbc.sql("""
                        INSERT INTO sign_in_throttle (document_hash, failed_sign_ins) VALUES (:hash, 0)
                        ON CONFLICT (document_hash) DO NOTHING
                        """)
                .param("hash", documentHash)
                .update();
        return jdbc.sql("SELECT locked_until FROM sign_in_throttle WHERE document_hash = :hash FOR UPDATE")
                .param("hash", documentHash)
                .query((rs, row) -> Optional.ofNullable(rs.getTimestamp("locked_until")).map(Timestamp::toInstant))
                .optional()
                .flatMap(locked -> locked);
    }

    /** Counts one more failure; the {@code max}-th in a row locks the document until {@code lockUntil}. */
    public void recordFailure(String documentHash, int max, Instant lockUntil) {
        jdbc.sql("""
                        INSERT INTO sign_in_throttle AS t (document_hash, failed_sign_ins, locked_until)
                        VALUES (:hash, 1, NULL)
                        ON CONFLICT (document_hash) DO UPDATE SET
                            failed_sign_ins = CASE WHEN t.failed_sign_ins + 1 >= :max THEN 0 ELSE t.failed_sign_ins + 1 END,
                            locked_until = CASE WHEN t.failed_sign_ins + 1 >= :max THEN CAST(:lockUntil AS TIMESTAMPTZ) ELSE NULL END
                        """)
                .param("hash", documentHash)
                .param("max", max)
                .param("lockUntil", Timestamp.from(lockUntil))
                .update();
    }

    /** Clears the failures but keeps the row, which the next sign-ins for the document lock on. */
    public void reset(String documentHash) {
        jdbc.sql("UPDATE sign_in_throttle SET failed_sign_ins = 0, locked_until = NULL WHERE document_hash = :hash")
                .param("hash", documentHash)
                .update();
    }
}
