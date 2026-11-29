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
     * When the document is locked out, until when. Locks the row, so concurrent sign-ins for one
     * document wait for each other once it has failed before.
     */
    public Optional<Instant> lockedUntil(String documentHash) {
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

    public void reset(String documentHash) {
        jdbc.sql("DELETE FROM sign_in_throttle WHERE document_hash = :hash").param("hash", documentHash).update();
    }
}
