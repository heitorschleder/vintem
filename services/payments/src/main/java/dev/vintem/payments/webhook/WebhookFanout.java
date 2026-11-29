package dev.vintem.payments.webhook;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Turns one payment event into one delivery per enabled endpoint of the payment's merchant.
 * Idempotent: the same event (by id) never creates a second delivery for an endpoint.
 */
@Component
public class WebhookFanout {

    private final WebhookEndpointRepository endpoints;
    private final WebhookDeliveryRepository deliveries;
    private final ObjectMapper json;
    private final TransactionTemplate tx;
    private final Clock clock;

    public WebhookFanout(WebhookEndpointRepository endpoints, WebhookDeliveryRepository deliveries, ObjectMapper json,
            TransactionTemplate tx, Clock clock) {
        this.endpoints = endpoints;
        this.deliveries = deliveries;
        this.json = json;
        this.tx = tx;
        this.clock = clock;
    }

    /**
     * @return how many deliveries were created
     * @throws JsonProcessingException when the payload is not a payment event; retrying will not help
     */
    public int accept(String payload) throws JsonProcessingException {
        JsonNode event = json.readTree(payload);
        UUID eventId = UUID.fromString(required(event, "id").asText());
        String type = required(event, "type").asText();
        UUID merchantId = UUID.fromString(required(required(event, "payment"), "merchantId").asText());
        Instant now = clock.instant();
        return tx.execute(status -> (int) endpoints.enabledOf(merchantId).stream()
                .filter(endpoint -> deliveries.insertIfAbsent(endpoint, eventId, type, payload, now))
                .count());
    }

    private static JsonNode required(JsonNode node, String field) throws JsonProcessingException {
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            throw new MalformedEventException("payment event has no '" + field + "'");
        }
        return value;
    }

    /** A payload that can never be processed. */
    static class MalformedEventException extends JsonProcessingException {
        MalformedEventException(String message) {
            super(message);
        }
    }
}
