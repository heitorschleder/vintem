package dev.vintem.payments.outbox;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

/**
 * Outbox health. A growing {@code vintem.outbox.pending} or {@code vintem.outbox.oldest.age} means
 * Kafka is unreachable or the relay is stuck; payments keep working meanwhile. The gauges query the
 * database when Prometheus scrapes, not on every event.
 */
@Component
class OutboxMetrics {

    private final Counter published;
    private final Counter failed;

    OutboxMetrics(MeterRegistry registry, OutboxRepository outbox) {
        Gauge.builder("vintem.outbox.pending", outbox, o -> o.backlog().pending())
                .description("Events not yet published to Kafka")
                .register(registry);
        Gauge.builder("vintem.outbox.oldest.age", outbox, o -> o.backlog().oldestAge().toMillis() / 1000.0)
                .description("Age of the oldest unpublished event")
                .baseUnit("seconds")
                .register(registry);
        this.published = Counter.builder("vintem.outbox.published").tag("result", "published").register(registry);
        this.failed = Counter.builder("vintem.outbox.published").tag("result", "failed").register(registry);
    }

    void published() {
        published.increment();
    }

    void failed() {
        failed.increment();
    }
}
