package dev.vintem.payments.webhook;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.time.Duration;
import org.springframework.stereotype.Component;

/** Send attempts timed by result, and the number of deliveries still waiting to succeed. */
@Component
class WebhookMetrics {

    private final MeterRegistry registry;

    WebhookMetrics(MeterRegistry registry, WebhookDeliveryRepository deliveries) {
        this.registry = registry;
        Gauge.builder("vintem.webhooks.backlog", deliveries, WebhookDeliveryRepository::pendingCount)
                .description("Deliveries not yet succeeded or given up")
                .register(registry);
    }

    void attempt(WebhookSender.Result result) {
        Timer.builder("vintem.webhooks.attempts")
                .tag("result", result(result))
                .publishPercentileHistogram()
                .register(registry)
                .record(Duration.ofMillis(result.durationMs()));
    }

    static String result(WebhookSender.Result result) {
        if (result.succeeded()) {
            return "success";
        }
        return result.status() != null ? "http_error" : "network_error";
    }
}
