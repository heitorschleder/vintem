package dev.vintem.payments.webhook;

import com.fasterxml.jackson.core.JsonProcessingException;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Reads payment events like any other consumer of {@code vintem.payments.v1}. The offset is committed
 * after the deliveries are stored, so a crash replays the event and the fan-out dedupes it.
 */
@Component
class WebhookEventListener {

    private final WebhookFanout fanout;

    WebhookEventListener(WebhookFanout fanout) {
        this.fanout = fanout;
    }

    @KafkaListener(
            id = "payments-webhooks",
            groupId = "payments-webhooks",
            topics = "${vintem.payments.topic}",
            autoStartup = "${vintem.payments.webhooks.listener.enabled:true}")
    void onEvent(String payload) throws JsonProcessingException {
        fanout.accept(payload);
    }
}
