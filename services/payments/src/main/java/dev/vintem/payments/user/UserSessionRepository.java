package dev.vintem.payments.user;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class UserSessionRepository {

    /** A live session and its user. */
    public record Active(UUID sessionId, MerchantUser user) {}

    private final JdbcClient jdbc;

    public UserSessionRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(UUID id, UUID userId, String tokenHash, Instant expiresAt, Instant now) {
        jdbc.sql("""
                        INSERT INTO user_session (id, user_id, token_hash, expires_at, created_at)
                        VALUES (:id, :user, :hash, :expiresAt, :now)
                        """)
                .param("id", id)
                .param("user", userId)
                .param("hash", tokenHash)
                .param("expiresAt", Timestamp.from(expiresAt))
                .param("now", Timestamp.from(now))
                .update();
    }

    public Optional<Active> findActive(String tokenHash, Instant now) {
        return jdbc.sql("""
                        SELECT s.id AS session_id, u.id, u.merchant_id, u.email, u.name, u.role, u.created_at
                        FROM user_session s JOIN merchant_user u ON u.id = s.user_id
                        WHERE s.token_hash = :hash AND s.expires_at > :now
                        """)
                .param("hash", tokenHash)
                .param("now", Timestamp.from(now))
                .query((rs, row) -> new Active(rs.getObject("session_id", UUID.class), UserRepository.map(rs)))
                .optional();
    }

    public void delete(UUID sessionId) {
        jdbc.sql("DELETE FROM user_session WHERE id = :id").param("id", sessionId).update();
    }
}
