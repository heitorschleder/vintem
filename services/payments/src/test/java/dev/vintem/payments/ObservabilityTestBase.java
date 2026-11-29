package dev.vintem.payments;

import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import io.opentelemetry.sdk.trace.data.SpanData;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;

/**
 * Payments tests with tracing and metrics on (Spring Boot turns both off in tests by default).
 * Finished spans land in an in-memory exporter instead of Tempo.
 */
@AutoConfigureObservability
@TestPropertySource(properties = "management.tracing.sampling.probability=1.0")
@Import(ObservabilityTestBase.Spans.class)
public abstract class ObservabilityTestBase extends PaymentsTestBase {

    private static final Duration WAIT = Duration.ofSeconds(15);

    @TestConfiguration
    static class Spans {
        @Bean
        InMemorySpanExporter inMemorySpanExporter() {
            return InMemorySpanExporter.create();
        }
    }

    @Autowired
    protected InMemorySpanExporter spans;

    protected List<SpanData> spansOf(String traceId) {
        return spans.getFinishedSpanItems().stream().filter(s -> s.getTraceId().equals(traceId)).toList();
    }

    /** Spans are exported in batches, so a span shows up a moment after it ends. */
    protected SpanData awaitSpan(Predicate<SpanData> match) {
        Instant deadline = Instant.now().plus(WAIT);
        while (Instant.now().isBefore(deadline)) {
            Optional<SpanData> found = spans.getFinishedSpanItems().stream().filter(match).findFirst();
            if (found.isPresent()) {
                return found.get();
            }
            sleep();
        }
        throw new AssertionError("no matching span within " + WAIT.toSeconds() + "s; spans: "
                + spans.getFinishedSpanItems().stream().map(SpanData::getName).toList());
    }

    protected static String attribute(SpanData span, String key) {
        return span.getAttributes().asMap().entrySet().stream()
                .filter(e -> e.getKey().getKey().equals(key))
                .map(e -> String.valueOf(e.getValue()))
                .findFirst()
                .orElse(null);
    }

    private static void sleep() {
        try {
            Thread.sleep(100);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
