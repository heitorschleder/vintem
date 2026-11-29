package dev.vintem.payments.outbox;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.vintem.payments.payment.PaymentResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class OutboxRepository {

    public record OutboxEvent(long id, UUID eventId, UUID aggregateId, String type, String payload, String traceParent) {}

    /** Unpublished events and how long the oldest has waited (zero when there are none). */
    public record Backlog(long pending, Duration oldestAge) {}

    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final TraceParent traceParent;

    public OutboxRepository(JdbcClient jdbc, ObjectMapper json, TraceParent traceParent) {
        this.jdbc = jdbc;
        this.json = json;
        this.traceParent = traceParent;
    }

    /**
     * Queues an event in the caller's transaction, so it exists exactly when the state change does.
     * Payload: {@code {id, type, occurredAt, payment, ...extra}}.
     */
    public void append(String type, PaymentResponse payment, Instant occurredAt, Map<String, Object> extra) {
        UUID eventId = UUID.randomUUID();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("id", eventId);
        payload.put("type", type);
        payload.put("occurredAt", occurredAt);
        payload.put("payment", payment);
        payload.putAll(extra);
        try {
            jdbc.sql("""
                            INSERT INTO outbox_event (event_id, aggregate_id, type, payload, trace_parent)
                            VALUES (:eventId, :aggregateId, :type, CAST(:payload AS jsonb), :traceParent)
                            """)
                    .param("eventId", eventId)
                    .param("aggregateId", payment.id())
                    .param("type", type)
                    .param("payload", json.writeValueAsString(payload))
                    .param("traceParent", traceParent.current())
                    .update();
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("event " + type + " could not be serialized", e);
        }
    }

    /** The oldest unpublished events, locked so concurrent relays skip them. */
    List<OutboxEvent> lockUnpublished(int limit) {
        return jdbc.sql("""
                        SELECT id, event_id, aggregate_id, type, payload::text AS payload, trace_parent FROM outbox_event
                        WHERE published_at IS NULL ORDER BY id LIMIT :limit FOR UPDATE SKIP LOCKED
                        """)
                .param("limit", limit)
                .query((rs, row) -> new OutboxEvent(
                        rs.getLong("id"),
                        rs.getObject("event_id", UUID.class),
                        rs.getObject("aggregate_id", UUID.class),
                        rs.getString("type"),
                        rs.getString("payload"),
                        rs.getString("trace_parent")))
                .list();
    }

    public Backlog backlog() {
        return jdbc.sql("""
                        SELECT count(*) AS pending,
                               coalesce(extract(epoch FROM now() - min(created_at)), 0) AS oldest_seconds
                        FROM outbox_event WHERE published_at IS NULL
                        """)
                .query((rs, row) -> new Backlog(rs.getLong("pending"),
                        Duration.ofMillis(Math.round(rs.getDouble("oldest_seconds") * 1000))))
                .single();
    }

    void markPublished(long id) {
        jdbc.sql("UPDATE outbox_event SET published_at = now() WHERE id = :id").param("id", id).update();
    }

    void markFailed(long id, String error) {
        jdbc.sql("UPDATE outbox_event SET attempts = attempts + 1, last_error = :error WHERE id = :id")
                .param("id", id)
                .param("error", error)
                .update();
    }
}
