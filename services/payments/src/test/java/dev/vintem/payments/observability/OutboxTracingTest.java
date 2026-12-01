package dev.vintem.payments.observability;

import static org.assertj.core.api.Assertions.assertThat;

import dev.vintem.payments.ObservabilityTestBase;
import dev.vintem.payments.PaymentsApi;
import dev.vintem.payments.TestMerchants;
import io.github.heitorschleder.reliability.outbox.OutboxRelay;
import io.micrometer.core.instrument.MeterRegistry;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.sdk.trace.data.SpanData;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestPropertySource;

/** The request trace survives the outbox: request → outbox row → relay → Kafka → webhook consumer. */
// Own topic: the webhook consumer group is fixed, so a listener in another test context on the same
// topic could take the partition and this context would never see its CONSUMER span.
@TestPropertySource(properties = {
        "vintem.payments.webhooks.listener.enabled=true",
        "vintem.payments.topic=vintem.payments.tracing-test"})
class OutboxTracingTest extends ObservabilityTestBase {

    @Autowired
    TestRestTemplate http;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    OutboxRelay relay;

    @Autowired
    MeterRegistry registry;

    @Test
    void theWebhookConsumerContinuesTheRequestTrace() {
        var api = new PaymentsApi(http, TestMerchants.create(http).apiKey());
        UUID id = api.authorize(1000);

        String stored = jdbc.sql("SELECT trace_parent FROM outbox_message WHERE message_key = CAST(:id AS text)")
                .param("id", id).query(String.class).single();
        assertThat(stored).matches("00-[0-9a-f]{32}-[0-9a-f]{16}-01");
        String traceId = stored.split("-")[1];
        awaitSpan(s -> s.getTraceId().equals(traceId) && s.getKind() == SpanKind.SERVER
                && "/payments/card".equals(attribute(s, "uri")));

        drain();

        awaitSpan(s -> s.getTraceId().equals(traceId) && s.getName().equals("outbox.publish"));
        awaitSpan(s -> s.getTraceId().equals(traceId) && s.getKind() == SpanKind.PRODUCER);
        awaitSpan(s -> s.getTraceId().equals(traceId) && s.getKind() == SpanKind.CONSUMER);
    }

    @Test
    void eventsWithoutTraceParentArePublishedAsRootSpans() {
        // A row queued before trace_parent existed.
        UUID eventId = UUID.randomUUID();
        jdbc.sql("""
                        INSERT INTO outbox_message (message_id, topic, message_key, type, payload)
                        VALUES (:eventId, 'vintem.payments.tracing-test', :key, 'payment.legacy', '{}')
                        """)
                .param("eventId", eventId)
                .param("key", UUID.randomUUID().toString())
                .update();

        drain();

        SpanData publish = awaitSpan(s -> s.getName().equals("outbox.publish")
                && "payment.legacy".equals(attribute(s, "message.type")));
        assertThat(publish.getParentSpanContext().isValid()).isFalse();
        assertThat(jdbc.sql("SELECT published_at IS NOT NULL FROM outbox_message WHERE message_id = :id")
                .param("id", eventId).query(Boolean.class).single()).isTrue();
    }

    @Test
    void outboxBacklogIsExposed() {
        new PaymentsApi(http).authorize(1000);
        assertThat(registry.get("reliability.outbox.pending").gauge().value()).isGreaterThan(0);

        drain();

        assertThat(registry.get("reliability.outbox.pending").gauge().value()).isZero();
        assertThat(registry.get("reliability.outbox.oldest.age").gauge().value()).isZero();
        assertThat(registry.get("reliability.outbox.sent").tag("result", "published").counter().count()).isPositive();
    }

    private void drain() {
        while (relay.publishBatch() > 0) {
            // events queued by earlier tests too
        }
    }
}
