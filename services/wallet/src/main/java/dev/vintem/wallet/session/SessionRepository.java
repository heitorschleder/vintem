package dev.vintem.wallet.session;

import dev.vintem.wallet.holder.Holder;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class SessionRepository {

    public record Active(UUID sessionId, Holder holder) {}

    private final JdbcClient jdbc;

    public SessionRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(UUID id, UUID holderId, String tokenHash, Instant expiresAt, Instant createdAt) {
        jdbc.sql("""
                        INSERT INTO session (id, holder_id, token_hash, expires_at, created_at)
                        VALUES (:id, :holder, :hash, :expires, :created)
                        """)
                .param("id", id)
                .param("holder", holderId)
                .param("hash", tokenHash)
                .param("expires", Timestamp.from(expiresAt))
                .param("created", Timestamp.from(createdAt))
                .update();
    }

    public Optional<Active> findActive(String tokenHash, Instant now) {
        return jdbc.sql("""
                        SELECT s.id AS session_id, h.id, h.name, h.document, h.ledger_account_id
                        FROM session s JOIN holder h ON h.id = s.holder_id
                        WHERE s.token_hash = :hash AND s.expires_at > :now
                        """)
                .param("hash", tokenHash)
                .param("now", Timestamp.from(now))
                .query((rs, row) -> new Active(rs.getObject("session_id", UUID.class), new Holder(
                        rs.getObject("id", UUID.class), rs.getString("name"), rs.getString("document").trim(),
                        rs.getObject("ledger_account_id", UUID.class))))
                .optional();
    }

    public void delete(UUID id) {
        jdbc.sql("DELETE FROM session WHERE id = :id").param("id", id).update();
    }
}
