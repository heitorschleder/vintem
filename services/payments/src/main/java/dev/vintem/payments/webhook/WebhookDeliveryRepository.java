package dev.vintem.payments.webhook;

import java.sql.Timestamp;
import java.time.Instant;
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
}
