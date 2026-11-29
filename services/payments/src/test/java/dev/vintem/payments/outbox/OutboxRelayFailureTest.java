package dev.vintem.payments.outbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import dev.vintem.payments.PaymentsTestBase;
import dev.vintem.payments.payment.PaymentMethod;
import dev.vintem.payments.payment.PaymentResponse;
import dev.vintem.payments.payment.PaymentStatus;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.errors.TimeoutException;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.tracing.Tracer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.transaction.support.TransactionTemplate;

class OutboxRelayFailureTest extends PaymentsTestBase {

    @Autowired
    OutboxRepository outbox;

    @Autowired
    OutboxRelay realRelay;

    @Autowired
    TransactionTemplate tx;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    Tracer tracer;

    @Autowired
    TraceParent traceParent;

    @Autowired
    OutboxMetrics metrics;

    @Autowired
    MeterRegistry registry;

    @Test
    @SuppressWarnings("unchecked")
    void kafkaOutageKeepsEventsQueuedInOrder() {
        while (realRelay.publishBatch() > 0) {
            // start from an empty queue
        }
        UUID paymentId = UUID.randomUUID();
        tx.executeWithoutResult(status -> {
            outbox.append("payment.authorized", snapshot(paymentId), Instant.now(), Map.of());
            outbox.append("payment.captured", snapshot(paymentId), Instant.now(), Map.of());
        });
        KafkaTemplate<String, String> kafka = mock(KafkaTemplate.class);
        when(kafka.send(any(ProducerRecord.class)))
                .thenReturn(CompletableFuture.failedFuture(new TimeoutException("broker unreachable (test)")));
        var relay = new OutboxRelay(outbox, kafka, tx, "vintem.payments.v1", tracer, traceParent, metrics);
        double failures = registry.get("vintem.outbox.published").tag("result", "failed").counter().count();

        assertThat(relay.publishBatch()).isZero();
        assertThat(registry.get("vintem.outbox.published").tag("result", "failed").counter().count())
                .isEqualTo(failures + 1);

        List<Row> rows = rows(paymentId);
        assertThat(rows).extracting(Row::published).containsExactly(false, false);
        assertThat(rows).extracting(Row::attempts).containsExactly(1, 0);
        assertThat(rows.getFirst().lastError()).contains("broker unreachable");

        when(kafka.send(any(ProducerRecord.class))).thenReturn(CompletableFuture.completedFuture(mock(SendResult.class)));
        assertThat(relay.publishBatch()).isEqualTo(2);
        assertThat(rows(paymentId)).extracting(Row::published).containsExactly(true, true);
    }

    record Row(boolean published, int attempts, String lastError) {}

    private List<Row> rows(UUID paymentId) {
        return jdbc.sql("SELECT published_at IS NOT NULL AS published, attempts, last_error FROM outbox_event WHERE aggregate_id = :id ORDER BY id")
                .param("id", paymentId)
                .query((rs, n) -> new Row(rs.getBoolean("published"), rs.getInt("attempts"), rs.getString("last_error")))
                .list();
    }

    private static PaymentResponse snapshot(UUID id) {
        Instant now = Instant.now();
        return new PaymentResponse(id, PaymentMethod.CARD, PaymentStatus.AUTHORIZED, SAMPLE_MERCHANT_ID, 100, "BRL",
                0, 0, "relay test", null, null, new PaymentResponse.Card("1111"), null, now, now);
    }
}
