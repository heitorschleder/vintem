package dev.vintem.payments.outbox;

import dev.vintem.payments.outbox.OutboxRepository.OutboxEvent;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.KafkaException;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Publishes outbox rows to Kafka, oldest first. Delivery is at least once: a crash between the
 * send and the commit publishes the event again, so consumers dedupe on the {@code event-id} header.
 * The batch stops at the first failure so events of one payment never overtake each other.
 */
@Component
public class OutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);
    private static final int BATCH = 100;
    private static final long SEND_TIMEOUT_SECONDS = 10;

    private final OutboxRepository outbox;
    private final KafkaTemplate<String, String> kafka;
    private final TransactionTemplate tx;
    private final String topic;
    private final Tracer tracer;
    private final TraceParent traceParent;
    private final OutboxMetrics metrics;

    OutboxRelay(OutboxRepository outbox, KafkaTemplate<String, String> kafka, TransactionTemplate tx,
            @Value("${vintem.payments.topic}") String topic, Tracer tracer, TraceParent traceParent,
            OutboxMetrics metrics) {
        this.outbox = outbox;
        this.kafka = kafka;
        this.tx = tx;
        this.topic = topic;
        this.tracer = tracer;
        this.traceParent = traceParent;
        this.metrics = metrics;
    }

    /**
     * Keeps going while batches come back full, so a backlog drains at the speed of Kafka instead of
     * one batch per tick. Stops at a short batch (queue empty) or a failure (retried next tick).
     */
    @Scheduled(fixedDelayString = "${vintem.payments.outbox.interval:500ms}")
    void run() {
        while (publishBatch() == BATCH) {
            // next batch
        }
    }

    /** Publishes up to one batch; returns how many events were published. */
    public int publishBatch() {
        return tx.execute(status -> {
            int published = 0;
            for (OutboxEvent event : outbox.lockUnpublished(BATCH)) {
                // Continues the trace of the request that queued the event; the Kafka producer span and
                // the traceparent header on the record hang off this span.
                Span span = traceParent.continuing(event.traceParent())
                        .name("outbox.publish")
                        .tag("event.type", event.type())
                        .tag("event.id", event.eventId().toString())
                        .start();
                try (Tracer.SpanInScope scope = tracer.withSpan(span)) {
                    send(event);
                } catch (ExecutionException | TimeoutException | KafkaException e) {
                    // KafkaTemplate throws instead of failing the future when the producer blocks (metadata timeout).
                    Throwable cause = e instanceof ExecutionException ? e.getCause() : e;
                    log.warn("outbox event {} not published: {}", event.eventId(), cause.toString());
                    span.error(cause);
                    outbox.markFailed(event.id(), cause.toString());
                    metrics.failed();
                    break;
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                } finally {
                    span.end();
                }
                outbox.markPublished(event.id());
                metrics.published();
                published++;
            }
            return published;
        });
    }

    private void send(OutboxEvent event) throws ExecutionException, TimeoutException, InterruptedException {
        var record = new ProducerRecord<>(topic, event.aggregateId().toString(), event.payload());
        record.headers().add("event-id", event.eventId().toString().getBytes(StandardCharsets.UTF_8));
        record.headers().add("event-type", event.type().getBytes(StandardCharsets.UTF_8));
        kafka.send(record).get(SEND_TIMEOUT_SECONDS, TimeUnit.SECONDS);
    }
}
