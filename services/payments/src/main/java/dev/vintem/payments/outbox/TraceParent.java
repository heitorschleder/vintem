package dev.vintem.payments.outbox;

import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.propagation.Propagator;
import java.util.HashMap;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Saves the current trace as a W3C {@code traceparent} value and continues it later. The outbox
 * hands an event from the request thread to the relay through the database, where no tracing
 * context travels by itself.
 */
@Component
class TraceParent {

    private static final String HEADER = "traceparent";

    private final Tracer tracer;
    private final Propagator propagator;

    TraceParent(Tracer tracer, Propagator propagator) {
        this.tracer = tracer;
        this.propagator = propagator;
    }

    /** The current span as a {@code traceparent} value, or null outside a traced request. */
    String current() {
        Span span = tracer.currentSpan();
        if (span == null) {
            return null;
        }
        Map<String, String> carrier = new HashMap<>();
        propagator.inject(span.context(), carrier, Map::put);
        return carrier.get(HEADER);
    }

    /** A builder for a span that continues {@code traceParent}, or starts a new trace when it is null. */
    Span.Builder continuing(String traceParent) {
        if (traceParent == null) {
            return tracer.spanBuilder().setNoParent();
        }
        return propagator.extract(Map.of(HEADER, traceParent), Map::get);
    }
}
