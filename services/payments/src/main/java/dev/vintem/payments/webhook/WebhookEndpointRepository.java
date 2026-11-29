package dev.vintem.payments.webhook;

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
public class WebhookEndpointRepository {

    private final JdbcClient jdbc;

    public WebhookEndpointRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Locks the merchant row so concurrent creations count endpoints one at a time. */
    void lockMerchant(UUID merchantId) {
        jdbc.sql("SELECT id FROM merchant WHERE id = :id FOR UPDATE").param("id", merchantId).query(UUID.class).single();
    }

    void insert(WebhookEndpoint endpoint) {
        jdbc.sql("""
                        INSERT INTO webhook_endpoint (id, merchant_id, url, secret, enabled, created_at)
                        VALUES (:id, :merchant, :url, :secret, true, :createdAt)
                        """)
                .param("id", endpoint.id())
                .param("merchant", endpoint.merchantId())
                .param("url", endpoint.url())
                .param("secret", endpoint.secret())
                .param("createdAt", Timestamp.from(endpoint.createdAt()))
                .update();
    }

    public List<WebhookEndpoint> enabledOf(UUID merchantId) {
        return jdbc.sql("SELECT * FROM webhook_endpoint WHERE merchant_id = :merchant AND enabled ORDER BY created_at, id")
                .param("merchant", merchantId)
                .query(WebhookEndpointRepository::map)
                .list();
    }

    public Optional<WebhookEndpoint> findById(UUID id) {
        return jdbc.sql("SELECT * FROM webhook_endpoint WHERE id = :id").param("id", id).query(WebhookEndpointRepository::map).optional();
    }

    /** Disables the endpoint and gives up on its pending deliveries. False when it is not an enabled endpoint of the merchant. */
    boolean disable(UUID merchantId, UUID id, Instant now) {
        int updated = jdbc.sql("UPDATE webhook_endpoint SET enabled = false WHERE id = :id AND merchant_id = :merchant AND enabled")
                .param("id", id)
                .param("merchant", merchantId)
                .update();
        if (updated == 0) {
            return false;
        }
        jdbc.sql("""
                        UPDATE webhook_delivery SET status = 'FAILED', last_error = 'endpoint deleted', completed_at = :now
                        WHERE endpoint_id = :id AND status = 'PENDING'
                        """)
                .param("id", id)
                .param("now", Timestamp.from(now))
                .update();
        return true;
    }

    private static WebhookEndpoint map(ResultSet rs, int row) throws SQLException {
        return new WebhookEndpoint(
                rs.getObject("id", UUID.class),
                rs.getObject("merchant_id", UUID.class),
                rs.getString("url"),
                rs.getString("secret"),
                rs.getBoolean("enabled"),
                rs.getTimestamp("created_at").toInstant());
    }
}
