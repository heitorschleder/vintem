package dev.vintem.payments.outbox;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.vintem.payments.payment.PaymentResponse;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class OutboxRepository {

    public record OutboxEvent(long id, UUID eventId, UUID aggregateId, String type, String payload) {}

    private final JdbcClient jdbc;
    private final ObjectMapper json;

    public OutboxRepository(JdbcClient jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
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
                            INSERT INTO outbox_event (event_id, aggregate_id, type, payload)
                            VALUES (:eventId, :aggregateId, :type, CAST(:payload AS jsonb))
                            """)
                    .param("eventId", eventId)
                    .param("aggregateId", payment.id())
                    .param("type", type)
                    .param("payload", json.writeValueAsString(payload))
                    .update();
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("event " + type + " could not be serialized", e);
        }
    }

    /** The oldest unpublished events, locked so concurrent relays skip them. */
    List<OutboxEvent> lockUnpublished(int limit) {
        return jdbc.sql("""
                        SELECT id, event_id, aggregate_id, type, payload::text AS payload FROM outbox_event
                        WHERE published_at IS NULL ORDER BY id LIMIT :limit FOR UPDATE SKIP LOCKED
                        """)
                .param("limit", limit)
                .query((rs, row) -> new OutboxEvent(
                        rs.getLong("id"),
                        rs.getObject("event_id", UUID.class),
                        rs.getObject("aggregate_id", UUID.class),
                        rs.getString("type"),
                        rs.getString("payload")))
                .list();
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
