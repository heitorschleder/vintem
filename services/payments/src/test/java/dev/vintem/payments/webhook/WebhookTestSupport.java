package dev.vintem.payments.webhook;

import dev.vintem.payments.PaymentsApi;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Shared steps of the webhook tests. */
final class WebhookTestSupport {

    private WebhookTestSupport() {}

    /** Registers an endpoint; returns its id and signing secret. */
    static Map.Entry<UUID, String> endpoint(PaymentsApi api, String url) {
        var body = api.post("/webhook-endpoints", null, Map.of("url", url)).getBody();
        return Map.entry(UUID.fromString(body.get("id").asText()), body.get("secret").asText());
    }

    /** The outbox payload of the payment's first event, exactly as the relay sends it to Kafka. */
    static String firstEventPayload(JdbcClient jdbc, UUID paymentId) {
        return jdbc.sql("SELECT payload::text FROM outbox_message WHERE message_key = CAST(:id AS text) ORDER BY id LIMIT 1")
                .param("id", paymentId)
                .query(String.class)
                .single();
    }

    static long deliveries(JdbcClient jdbc, UUID endpointId) {
        return jdbc.sql("SELECT count(*) FROM webhook_delivery WHERE endpoint_id = :id")
                .param("id", endpointId)
                .query(Long.class)
                .single();
    }
}
