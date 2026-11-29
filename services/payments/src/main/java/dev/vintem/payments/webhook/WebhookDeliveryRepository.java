package dev.vintem.payments.webhook;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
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

    long pendingCount() {
        return jdbc.sql("SELECT count(*) FROM webhook_delivery WHERE status = 'PENDING'").query(Long.class).single();
    }

    /**
     * Claims up to {@code limit} due deliveries: counts the attempt and moves {@code next_attempt_at}
     * past the lease, in one statement. Rows another transaction is claiming are skipped.
     *
     * <p>The batch comes back oldest-first (by when it was due, then by when it was queued), so events
     * queued together reach the endpoint in order. {@code UPDATE … RETURNING} has no order of its own,
     * hence the outer sort on the pre-claim due time.
     */
    List<WebhookDelivery> claimDue(Instant now, Duration lease, int limit) {
        return jdbc.sql("""
                        WITH due AS (
                            SELECT id, next_attempt_at FROM webhook_delivery
                            WHERE status = 'PENDING' AND next_attempt_at <= :now
                            ORDER BY next_attempt_at LIMIT :limit FOR UPDATE SKIP LOCKED
                        ), claimed AS (
                            UPDATE webhook_delivery d SET attempts = d.attempts + 1, next_attempt_at = :leaseUntil
                            FROM due, webhook_endpoint e
                            WHERE d.id = due.id AND e.id = d.endpoint_id
                            RETURNING d.id, d.event_id, d.event_type, d.payload::text AS payload, d.attempts, e.url, e.secret,
                                      due.next_attempt_at AS due_at, d.created_at
                        )
                        SELECT * FROM claimed ORDER BY due_at, created_at, id
                        """)
                .param("now", Timestamp.from(now))
                .param("leaseUntil", Timestamp.from(now.plus(lease)))
                .param("limit", limit)
                .query((rs, row) -> new WebhookDelivery(
                        rs.getObject("id", UUID.class),
                        rs.getObject("event_id", UUID.class),
                        rs.getString("event_type"),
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

    void succeed(UUID id, int claimedAttempts, int responseStatus, Instant now) {
        finish(id, claimedAttempts, "SUCCEEDED", responseStatus, null, now);
    }

    void fail(UUID id, int claimedAttempts, Integer responseStatus, String error, Instant now) {
        finish(id, claimedAttempts, "FAILED", responseStatus, error, now);
    }

    void retryAt(UUID id, int claimedAttempts, Integer responseStatus, String error, Instant next) {
        jdbc.sql("""
                        UPDATE webhook_delivery SET next_attempt_at = :next, last_response_status = :status, last_error = :error
                        WHERE id = :id AND status = 'PENDING' AND attempts = :claimed
                        """)
                .param("id", id)
                .param("claimed", claimedAttempts)
                .param("next", Timestamp.from(next))
                .param("status", responseStatus)
                .param("error", error)
                .update();
    }

    /**
     * Results are fenced by the attempt number of the claim: a dispatcher whose lease expired (and
     * whose delivery was claimed again) cannot overwrite the newer attempt. Only PENDING rows move: an
     * endpoint deleted mid-send already marked its delivery FAILED.
     */
    private void finish(UUID id, int claimedAttempts, String status, Integer responseStatus, String error, Instant now) {
        jdbc.sql("""
                        UPDATE webhook_delivery SET status = :status, last_response_status = :responseStatus,
                                                    last_error = :error, completed_at = :now
                        WHERE id = :id AND status = 'PENDING' AND attempts = :claimed
                        """)
                .param("id", id)
                .param("claimed", claimedAttempts)
                .param("status", status)
                .param("responseStatus", responseStatus)
                .param("error", error)
                .param("now", Timestamp.from(now))
                .update();
    }

    List<DeliveryView> list(UUID merchantId, UUID endpointId, DeliveryStatus status, int limit) {
        return jdbc.sql("""
                        SELECT * FROM webhook_delivery
                        WHERE merchant_id = :merchant
                          AND (CAST(:endpoint AS uuid) IS NULL OR endpoint_id = :endpoint)
                          AND (CAST(:status AS text) IS NULL OR status = :status)
                        ORDER BY created_at DESC, id DESC LIMIT :limit
                        """)
                .param("merchant", merchantId)
                .param("endpoint", endpointId)
                .param("status", status == null ? null : status.name())
                .param("limit", limit)
                .query(WebhookDeliveryRepository::view)
                .list();
    }

    Optional<DeliveryView> find(UUID merchantId, UUID id) {
        return jdbc.sql("SELECT * FROM webhook_delivery WHERE id = :id AND merchant_id = :merchant")
                .param("id", id)
                .param("merchant", merchantId)
                .query(WebhookDeliveryRepository::view)
                .optional()
                .map(delivery -> delivery.withAttempts(attempts(id)));
    }

    /** Makes a FAILED delivery of an enabled endpoint due now with a fresh attempt budget. */
    boolean retry(UUID merchantId, UUID id, Instant now) {
        return jdbc.sql("""
                        UPDATE webhook_delivery d SET status = 'PENDING', attempts = 0, next_attempt_at = :now, completed_at = NULL
                        FROM webhook_endpoint e
                        WHERE d.id = :id AND d.merchant_id = :merchant AND d.status = 'FAILED'
                          AND e.id = d.endpoint_id AND e.enabled
                        """)
                .param("id", id)
                .param("merchant", merchantId)
                .param("now", Timestamp.from(now))
                .update() == 1;
    }

    private List<DeliveryView.Attempt> attempts(UUID deliveryId) {
        return jdbc.sql("SELECT * FROM webhook_attempt WHERE delivery_id = :id ORDER BY id")
                .param("id", deliveryId)
                .query((rs, row) -> new DeliveryView.Attempt(
                        rs.getTimestamp("attempted_at").toInstant(),
                        (Integer) rs.getObject("response_status"),
                        rs.getString("error"),
                        rs.getInt("duration_ms")))
                .list();
    }

    private static DeliveryView view(ResultSet rs, int row) throws SQLException {
        DeliveryStatus status = DeliveryStatus.valueOf(rs.getString("status"));
        Timestamp completed = rs.getTimestamp("completed_at");
        return new DeliveryView(
                rs.getObject("id", UUID.class),
                rs.getObject("endpoint_id", UUID.class),
                rs.getObject("event_id", UUID.class),
                rs.getString("event_type"),
                rs.getString("payload"),
                status,
                rs.getInt("attempts"),
                status == DeliveryStatus.PENDING ? rs.getTimestamp("next_attempt_at").toInstant() : null,
                (Integer) rs.getObject("last_response_status"),
                rs.getString("last_error"),
                rs.getTimestamp("created_at").toInstant(),
                completed == null ? null : completed.toInstant(),
                null);
    }
}
