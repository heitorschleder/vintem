package dev.vintem.payments.user;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class InviteRepository {

    private static final String COLUMNS = "id, merchant_id, email, role, created_at, expires_at";

    private final JdbcClient jdbc;

    public InviteRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Stores {@code invite}, replacing a pending invite of the same address to the same merchant. */
    public void replace(Invite invite, String tokenHash, UUID invitedBy) {
        jdbc.sql("DELETE FROM merchant_invite WHERE merchant_id = :merchant AND email = :email")
                .param("merchant", invite.merchantId())
                .param("email", invite.email())
                .update();
        jdbc.sql("""
                        INSERT INTO merchant_invite (id, merchant_id, email, role, token_hash, invited_by, created_at, expires_at)
                        VALUES (:id, :merchant, :email, :role, :hash, :invitedBy, :createdAt, :expiresAt)
                        """)
                .param("id", invite.id())
                .param("merchant", invite.merchantId())
                .param("email", invite.email())
                .param("role", invite.role().name())
                .param("hash", tokenHash)
                .param("invitedBy", invitedBy)
                .param("createdAt", Timestamp.from(invite.createdAt()))
                .param("expiresAt", Timestamp.from(invite.expiresAt()))
                .update();
    }

    public Optional<Invite> findLive(String tokenHash, Instant now) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM merchant_invite WHERE token_hash = :hash AND expires_at > :now")
                .param("hash", tokenHash)
                .param("now", Timestamp.from(now))
                .query((rs, row) -> map(rs))
                .optional();
    }

    /** Like {@link #findLive}, locking the row so two accepts of one invite run one after the other. */
    public Optional<Invite> lockLive(String tokenHash, Instant now) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM merchant_invite WHERE token_hash = :hash AND expires_at > :now FOR UPDATE")
                .param("hash", tokenHash)
                .param("now", Timestamp.from(now))
                .query((rs, row) -> map(rs))
                .optional();
    }

    public List<Invite> listLive(UUID merchantId, Instant now) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM merchant_invite WHERE merchant_id = :merchant AND expires_at > :now ORDER BY created_at")
                .param("merchant", merchantId)
                .param("now", Timestamp.from(now))
                .query((rs, row) -> map(rs))
                .list();
    }

    /** @return false when the merchant has no invite with that id */
    public boolean delete(UUID merchantId, UUID id) {
        return jdbc.sql("DELETE FROM merchant_invite WHERE merchant_id = :merchant AND id = :id")
                .param("merchant", merchantId)
                .param("id", id)
                .update() == 1;
    }

    private static Invite map(ResultSet rs) throws SQLException {
        return new Invite(rs.getObject("id", UUID.class), rs.getObject("merchant_id", UUID.class), rs.getString("email"),
                Role.valueOf(rs.getString("role")), rs.getTimestamp("created_at").toInstant(),
                rs.getTimestamp("expires_at").toInstant());
    }
}
