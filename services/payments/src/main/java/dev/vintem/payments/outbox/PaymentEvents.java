package dev.vintem.payments.outbox;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.vintem.payments.payment.PaymentResponse;
import io.github.heitorschleder.reliability.outbox.Outbox;
import io.github.heitorschleder.reliability.outbox.OutboxMessage;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Payment events, queued through the starter's transactional outbox (ADR 0005, ADR 0015). Payload:
 * {@code {id, type, occurredAt, payment, ...extra}}. Kafka key: the payment id, so the events of one payment stay
 * in order. The payload {@code id} also goes out as the {@code event-id} header, which consumers dedupe on.
 */
@Component
public class PaymentEvents {

    /** Header with the payload's {@code id}. The starter's own message id goes out as {@code message-id}. */
    public static final String EVENT_ID_HEADER = "event-id";

    private final Outbox outbox;
    private final ObjectMapper json;
    private final String topic;

    PaymentEvents(Outbox outbox, ObjectMapper json, @Value("${vintem.payments.topic}") String topic) {
        this.outbox = outbox;
        this.json = json;
        this.topic = topic;
    }

    /** Queues an event in the caller's transaction, so it exists exactly when the state change does. */
    public void append(String type, PaymentResponse payment, Instant occurredAt, Map<String, Object> extra) {
        UUID eventId = UUID.randomUUID();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("id", eventId);
        payload.put("type", type);
        payload.put("occurredAt", occurredAt);
        payload.put("payment", payment);
        payload.putAll(extra);
        try {
            outbox.append(new OutboxMessage(topic, payment.id().toString(), type, json.writeValueAsString(payload),
                    Map.of(EVENT_ID_HEADER, eventId.toString())));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("event " + type + " could not be serialized", e);
        }
    }
}
