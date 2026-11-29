package dev.vintem.payments.webhook;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class WebhookDeliveryRepository {

    private final JdbcClient jdbc;

    public WebhookDeliveryRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Queues the event for the endpoint, due now. False when this endpoint already has the event. */
    boolean insertIfAbsent(WebhookEndpoint endpoint, UUID eventId, String eventType, String payload, Instant now) {
        return jdbc.sql("""
                        INSERT INTO webhook_delivery (id, endpoint_id, merchant_id, event_id, event_type, payload, status,
                                                      next_attempt_at, created_at)
                        VALUES (:id, :endpoint, :merchant, :eventId, :type, CAST(:payload AS jsonb), 'PENDING', :now, :now)
                        ON CONFLICT (endpoint_id, event_id) DO NOTHING
                        """)
                .param("id", UUID.randomUUID())
                .param("endpoint", endpoint.id())
                .param("merchant", endpoint.merchantId())
                .param("eventId", eventId)
                .param("type", eventType)
                .param("payload", payload)
                .param("now", Timestamp.from(now))
                .update() == 1;
    }

    /**
     * Claims up to {@code limit} due deliveries: counts the attempt and moves {@code next_attempt_at}
     * past the lease, in one statement. Rows another transaction is claiming are skipped.
     */
    List<WebhookDelivery> claimDue(Instant now, Duration lease, int limit) {
        return jdbc.sql("""
                        UPDATE webhook_delivery d SET attempts = d.attempts + 1, next_attempt_at = :leaseUntil
                        FROM webhook_endpoint e
                        WHERE e.id = d.endpoint_id AND d.id IN (
                            SELECT id FROM webhook_delivery
                            WHERE status = 'PENDING' AND next_attempt_at <= :now
                            ORDER BY next_attempt_at LIMIT :limit FOR UPDATE SKIP LOCKED)
                        RETURNING d.id, d.event_id, d.payload::text AS payload, d.attempts, e.url, e.secret
                        """)
                .param("now", Timestamp.from(now))
                .param("leaseUntil", Timestamp.from(now.plus(lease)))
                .param("limit", limit)
                .query((rs, row) -> new WebhookDelivery(
                        rs.getObject("id", UUID.class),
                        rs.getObject("event_id", UUID.class),
                        rs.getString("payload"),
                        rs.getInt("attempts"),
                        rs.getString("url"),
                        rs.getString("secret")))
                .list();
    }

    void recordAttempt(UUID deliveryId, Instant at, Integer responseStatus, String error, long durationMs) {
        jdbc.sql("""
                        INSERT INTO webhook_attempt (delivery_id, attempted_at, response_status, error, duration_ms)
                        VALUES (:id, :at, :status, :error, :duration)
                        """)
                .param("id", deliveryId)
                .param("at", Timestamp.from(at))
                .param("status", responseStatus)
                .param("error", error)
                .param("duration", (int) Math.min(durationMs, Integer.MAX_VALUE))
                .update();
    }

    void succeed(UUID id, int responseStatus, Instant now) {
        finish(id, "SUCCEEDED", responseStatus, null, now);
    }

    void fail(UUID id, Integer responseStatus, String error, Instant now) {
        finish(id, "FAILED", responseStatus, error, now);
    }

    void retryAt(UUID id, Integer responseStatus, String error, Instant next) {
        jdbc.sql("""
                        UPDATE webhook_delivery SET next_attempt_at = :next, last_response_status = :status, last_error = :error
                        WHERE id = :id AND status = 'PENDING'
                        """)
                .param("id", id)
                .param("next", Timestamp.from(next))
                .param("status", responseStatus)
                .param("error", error)
                .update();
    }

    /** Only PENDING rows move: an endpoint deleted mid-send already marked its delivery FAILED. */
    private void finish(UUID id, String status, Integer responseStatus, String error, Instant now) {
        jdbc.sql("""
                        UPDATE webhook_delivery SET status = :status, last_response_status = :responseStatus,
                                                    last_error = :error, completed_at = :now
                        WHERE id = :id AND status = 'PENDING'
                        """)
                .param("id", id)
                .param("status", status)
                .param("responseStatus", responseStatus)
                .param("error", error)
                .param("now", Timestamp.from(now))
                .update();
    }
}
