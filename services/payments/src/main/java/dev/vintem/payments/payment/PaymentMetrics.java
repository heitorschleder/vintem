package dev.vintem.payments.payment;

import dev.vintem.payments.risk.RiskSignal;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.Locale;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Counts new payments and fired risk rules. Counted after commit: a payment rolled back by a
 * ledger outage or a lost race never shows up, and a replayed idempotency key never reaches here.
 */
@Component
public class PaymentMetrics {

    private final MeterRegistry registry;

    public PaymentMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    public void created(Payment payment) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    record(payment);
                }
            });
        } else {
            record(payment);
        }
    }

    private void record(Payment payment) {
        registry.counter("vintem.payments",
                "method", lower(payment.method().name()),
                "status", lower(payment.status().name()),
                "reason", payment.declineReason() == null ? "none" : payment.declineReason()).increment();
        if (payment.risk() != null) {
            for (RiskSignal signal : payment.risk().signals()) {
                registry.counter("vintem.risk.signals", "rule", signal.rule()).increment();
            }
        }
    }

    private static String lower(String value) {
        return value.toLowerCase(Locale.ROOT);
    }
}
