package dev.vintem.payments.webhook;

import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Sends due deliveries. Claiming a delivery pushes its {@code next_attempt_at} past a lease, so no
 * other dispatcher picks it up while it is in flight, and no database lock is held during the HTTP
 * call. A crash mid-send leaves the delivery due again after the lease: delivery is at least once,
 * and receivers dedupe on {@code webhook-id}.
 */
@Component
public class WebhookDispatcher {

    private final WebhookDeliveryRepository deliveries;
    private final WebhookSender sender;
    private final WebhookProperties properties;
    private final WebhookBackoff backoff;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final Tracer tracer;
    private final WebhookMetrics metrics;

    public WebhookDispatcher(WebhookDeliveryRepository deliveries, WebhookSender sender, WebhookProperties properties,
            TransactionTemplate tx, Clock clock, Tracer tracer, WebhookMetrics metrics) {
        this.deliveries = deliveries;
        this.sender = sender;
        this.properties = properties;
        this.backoff = new WebhookBackoff(properties.baseDelay(), properties.maxDelay());
        this.tx = tx;
        this.clock = clock;
        this.tracer = tracer;
        this.metrics = metrics;
    }

    /** Keeps going while batches come back full, so a backlog drains without waiting a tick per batch. */
    @Scheduled(fixedDelayString = "${vintem.payments.webhooks.interval:1s}")
    void run() {
        while (dispatchDue() == properties.batchSize()) {
            // next batch
        }
    }

    /** Sends one batch of due deliveries; returns how many attempts were made. */
    public int dispatchDue() {
        List<WebhookDelivery> claimed = tx.execute(
                status -> deliveries.claimDue(clock.instant(), properties.lease(), properties.batchSize()));
        for (WebhookDelivery delivery : claimed) {
            Instant now = clock.instant();
            WebhookSender.Result result = send(delivery, now);
            tx.executeWithoutResult(status -> record(delivery, result, now));
        }
        return claimed.size();
    }

    /**
     * One span per attempt, a trace of its own: the delivery may run minutes after the request
     * that caused it. The URL stays out of the span; it can carry a merchant's token.
     */
    private WebhookSender.Result send(WebhookDelivery delivery, Instant now) {
        Span span = tracer.spanBuilder().setNoParent()
                .name("webhook.send")
                .kind(Span.Kind.CLIENT)
                .tag("webhook.event_type", delivery.eventType())
                .tag("webhook.event_id", delivery.eventId().toString())
                .tag("webhook.attempt", delivery.attempts())
                .start();
        try (Tracer.SpanInScope scope = tracer.withSpan(span)) {
            WebhookSender.Result result = sender.send(delivery, now);
            span.tag("webhook.result", WebhookMetrics.result(result));
            if (result.status() != null) {
                span.tag("http.status_code", result.status());
            }
            if (result.error() != null) {
                span.error(new WebhookSendException(result.error()));
            }
            metrics.attempt(result);
            return result;
        } finally {
            span.end();
        }
    }

    private void record(WebhookDelivery delivery, WebhookSender.Result result, Instant now) {
        deliveries.recordAttempt(delivery.id(), now, result.status(), result.error(), result.durationMs());
        if (result.succeeded()) {
            deliveries.succeed(delivery.id(), delivery.attempts(), result.status(), now);
        } else if (delivery.attempts() >= properties.maxAttempts()) {
            deliveries.fail(delivery.id(), delivery.attempts(), result.status(), result.error(), now);
        } else {
            double jitter = 0.8 + ThreadLocalRandom.current().nextDouble() * 0.4;
            deliveries.retryAt(delivery.id(), delivery.attempts(), result.status(), result.error(),
                    now.plus(backoff.delayAfter(delivery.attempts(), jitter)));
        }
    }
}
