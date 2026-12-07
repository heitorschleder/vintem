package dev.vintem.wallet.pix;

import dev.vintem.wallet.payments.PaymentsUnavailableException;
import java.time.Clock;
import java.time.Duration;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Finishes charge payments left PENDING by a payments outage when the app never retries them. Payments
 * keys the settlement by the payment's reference, so this is safe even if the first call did pay.
 */
@Component
public class PendingChargePaymentResumer {

    private static final Logger log = LoggerFactory.getLogger(PendingChargePaymentResumer.class);
    /** Younger payments are left to the client's own retry. */
    private static final Duration MIN_AGE = Duration.ofSeconds(10);
    private static final int BATCH = 50;

    private final ChargePaymentRepository payments;
    private final ChargePaymentService service;
    private final Clock clock;

    public PendingChargePaymentResumer(ChargePaymentRepository payments, ChargePaymentService service, Clock clock) {
        this.payments = payments;
        this.service = service;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${vintem.wallet.resume-interval:10s}")
    void run() {
        resume();
    }

    /** Completes PENDING payments older than ten seconds; returns how many it finished. */
    public int resume() {
        int finished = 0;
        for (UUID id : payments.pendingCreatedBefore(clock.instant().minus(MIN_AGE), BATCH)) {
            try {
                if (service.complete(id)) {
                    finished++;
                }
            } catch (PaymentsUnavailableException e) {
                log.warn("payments unavailable; charge payment {} stays pending: {}", id, e.getMessage());
            } catch (RuntimeException e) {
                // Already marked FAILED by complete(); one bad payment must not hold up the rest.
                log.warn("charge payment {} failed: {}", id, e.getMessage());
            }
        }
        return finished;
    }
}
