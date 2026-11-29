package dev.vintem.payments.merchant;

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
public class ApiKeyRepository {

    private final JdbcClient jdbc;

    public ApiKeyRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    void insert(ApiKey key, String secretHash) {
        jdbc.sql("""
                        INSERT INTO api_key (id, merchant_id, label, secret_hash, hint, created_at)
                        VALUES (:id, :merchant, :label, :hash, :hint, :createdAt)
                        """)
                .param("id", key.id())
                .param("merchant", key.merchantId())
                .param("label", key.label())
                .param("hash", secretHash)
                .param("hint", key.hint())
                .param("createdAt", Timestamp.from(key.createdAt()))
                .update();
    }

    public List<ApiKey> listByMerchant(UUID merchantId) {
        return jdbc.sql("SELECT * FROM api_key WHERE merchant_id = :merchant ORDER BY created_at, id")
                .param("merchant", merchantId)
                .query(ApiKeyRepository::map)
                .list();
    }

    /** The id of the key with this secret hash, revoked or not. */
    Optional<UUID> idByHash(String secretHash) {
        return jdbc.sql("SELECT id FROM api_key WHERE secret_hash = :hash")
                .param("hash", secretHash)
                .query(UUID.class)
                .optional();
    }

    /** The merchant's active keys, locked so two concurrent revocations cannot remove the last one. */
    List<ApiKey> lockActive(UUID merchantId) {
        return jdbc.sql("SELECT * FROM api_key WHERE merchant_id = :merchant AND revoked_at IS NULL ORDER BY id FOR UPDATE")
                .param("merchant", merchantId)
                .query(ApiKeyRepository::map)
                .list();
    }

    void revoke(UUID id, Instant now) {
        jdbc.sql("UPDATE api_key SET revoked_at = :now WHERE id = :id AND revoked_at IS NULL")
                .param("id", id)
                .param("now", Timestamp.from(now))
                .update();
    }

    static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp value = rs.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }

    static ApiKey map(ResultSet rs, int row) throws SQLException {
        return new ApiKey(
                rs.getObject("id", UUID.class),
                rs.getObject("merchant_id", UUID.class),
                rs.getString("label"),
                rs.getString("hint"),
                instant(rs, "created_at"),
                instant(rs, "last_used_at"),
                instant(rs, "revoked_at"));
    }
}
