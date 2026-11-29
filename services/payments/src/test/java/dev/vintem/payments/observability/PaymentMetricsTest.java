package dev.vintem.payments.observability;

import static dev.vintem.payments.PaymentsApi.cardRequest;
import static dev.vintem.payments.PaymentsApi.key;
import static dev.vintem.payments.PaymentsApi.pixRequest;
import static org.assertj.core.api.Assertions.assertThat;

import dev.vintem.payments.ObservabilityTestBase;
import dev.vintem.payments.PaymentsApi;
import dev.vintem.payments.card.SandboxCards;
import dev.vintem.payments.payment.Payment;
import dev.vintem.payments.payment.PaymentMethod;
import dev.vintem.payments.payment.PaymentMetrics;
import dev.vintem.payments.payment.PaymentStatus;
import dev.vintem.payments.risk.RiskAssessment;
import dev.vintem.payments.risk.RiskSignal;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.support.TransactionTemplate;

class PaymentMetricsTest extends ObservabilityTestBase {

    @Autowired
    TestRestTemplate http;

    @Autowired
    MeterRegistry registry;

    @Autowired
    PaymentMetrics metrics;

    @Autowired
    TransactionTemplate tx;

    @Test
    void countsAuthorizedDeclinedAndPendingPayments() {
        var api = new PaymentsApi(http);
        double authorized = created("card", "authorized", "none");
        double declined = created("card", "declined", "do_not_honor");
        double pending = created("pix", "pending", "none");

        api.post("/payments/card", key(), cardRequest(1000, SandboxCards.APPROVED));
        api.post("/payments/card", key(), cardRequest(1000, SandboxCards.DO_NOT_HONOR));
        api.post("/payments/pix", key(), pixRequest(1000));

        assertThat(created("card", "authorized", "none")).isEqualTo(authorized + 1);
        assertThat(created("card", "declined", "do_not_honor")).isEqualTo(declined + 1);
        assertThat(created("pix", "pending", "none")).isEqualTo(pending + 1);
    }

    @Test
    void aReplayedKeyIsCountedOnce() {
        var api = new PaymentsApi(http);
        double before = created("card", "authorized", "none");
        String key = key();
        var body = cardRequest(1100, SandboxCards.APPROVED);

        api.post("/payments/card", key, body);
        var replay = api.post("/payments/card", key, body);

        assertThat(replay.getHeaders().getFirst("Idempotent-Replayed")).isEqualTo("true");
        assertThat(created("card", "authorized", "none")).isEqualTo(before + 1);
    }

    @Test
    void countsFiredRiskRules() {
        var api = new PaymentsApi(http);
        double highAmount = signals("high_amount");
        double authorized = created("card", "authorized", "none");

        api.post("/payments/card", key(), cardRequest(500_000, SandboxCards.APPROVED));

        assertThat(signals("high_amount")).isEqualTo(highAmount + 1);
        assertThat(created("card", "authorized", "none")).isEqualTo(authorized + 1);
    }

    @Test
    void aRolledBackPaymentIsNotCounted() {
        double before = created("card", "authorized", "none");
        double velocity = signals("card_velocity");
        Instant now = Instant.now();
        var payment = new Payment(UUID.randomUUID(), PaymentMethod.CARD, PaymentStatus.AUTHORIZED, SAMPLE_MERCHANT_ID,
                UUID.fromString(MERCHANT), 1000, "BRL", 0, 0, "Order 1001", "1111", null, null, null, null, now, now,
                "fp", new RiskAssessment(60, List.of(new RiskSignal("card_velocity", 60, "busy card"))));

        tx.executeWithoutResult(status -> {
            metrics.created(payment);
            status.setRollbackOnly();
        });

        assertThat(created("card", "authorized", "none")).isEqualTo(before);
        assertThat(signals("card_velocity")).isEqualTo(velocity);
    }

    @Test
    void metricsAppearInPrometheusFormat() {
        new PaymentsApi(http).post("/payments/card", key(), cardRequest(1200, SandboxCards.APPROVED));

        var scrape = http.getForEntity("/actuator/prometheus", String.class);

        assertThat(scrape.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(scrape.getBody()).containsPattern("vintem_payments_total\\{[^}]*method=\"card\"");
    }

    private double created(String method, String status, String reason) {
        Counter counter = registry.find("vintem.payments")
                .tags("method", method, "status", status, "reason", reason).counter();
        return counter == null ? 0 : counter.count();
    }

    private double signals(String rule) {
        Counter counter = registry.find("vintem.risk.signals").tag("rule", rule).counter();
        return counter == null ? 0 : counter.count();
    }
}
