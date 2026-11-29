package dev.vintem.payments.payment;

import dev.vintem.payments.ledger.LedgerUnavailableException;
import java.time.Clock;
import java.time.Duration;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Finishes operations left PENDING by a ledger outage when no client retries them. The ledger
 * idempotency key makes this safe even if the first attempt did reach the ledger.
 */
@Component
public class PendingOperationResumer {

    private static final Logger log = LoggerFactory.getLogger(PendingOperationResumer.class);
    private static final Duration MIN_AGE = Duration.ofSeconds(10);
    private static final int BATCH = 50;

    private final OperationRepository operations;
    private final OperationCompleter completer;
    private final Clock clock;

    public PendingOperationResumer(OperationRepository operations, OperationCompleter completer, Clock clock) {
        this.operations = operations;
        this.completer = completer;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${vintem.payments.resume-interval:5s}")
    void run() {
        resumeDue(MIN_AGE);
    }

    /** Completes PENDING operations older than {@code minAge}; returns how many it finished. */
    public int resumeDue(Duration minAge) {
        int finished = 0;
        for (UUID operationId : operations.pendingCreatedBefore(clock.instant().minus(minAge), BATCH)) {
            try {
                if (completer.complete(operationId)) {
                    finished++;
                }
            } catch (LedgerUnavailableException e) {
                log.warn("ledger unavailable; operation {} stays pending: {}", operationId, e.getMessage());
            } catch (RuntimeException e) {
                // Already marked FAILED by the completer; one bad operation must not hold up the rest.
                log.warn("operation {} failed: {}", operationId, e.getMessage());
            }
        }
        return finished;
    }
}
