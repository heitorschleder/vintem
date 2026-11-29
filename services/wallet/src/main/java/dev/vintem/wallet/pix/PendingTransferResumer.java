package dev.vintem.wallet.pix;

import dev.vintem.wallet.ledger.LedgerUnavailableException;
import java.time.Clock;
import java.time.Duration;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Finishes transfers left PENDING by a ledger outage when the app never retries them. The ledger
 * idempotency key makes this safe even if the first attempt did reach the ledger.
 */
@Component
public class PendingTransferResumer {

    private static final Logger log = LoggerFactory.getLogger(PendingTransferResumer.class);
    /** Younger transfers are left to the client's own retry. */
    private static final Duration MIN_AGE = Duration.ofSeconds(10);
    private static final int BATCH = 50;

    private final TransferRepository transfers;
    private final TransferService service;
    private final Clock clock;

    public PendingTransferResumer(TransferRepository transfers, TransferService service, Clock clock) {
        this.transfers = transfers;
        this.service = service;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${vintem.wallet.resume-interval:10s}")
    void run() {
        resume();
    }

    /** Completes PENDING transfers older than ten seconds; returns how many it finished. */
    public int resume() {
        int finished = 0;
        for (UUID id : transfers.pendingCreatedBefore(clock.instant().minus(MIN_AGE), BATCH)) {
            try {
                if (service.complete(id)) {
                    finished++;
                }
            } catch (LedgerUnavailableException e) {
                log.warn("ledger unavailable; transfer {} stays pending: {}", id, e.getMessage());
            } catch (RuntimeException e) {
                // Already marked FAILED by complete(); one bad transfer must not hold up the rest.
                log.warn("transfer {} failed: {}", id, e.getMessage());
            }
        }
        return finished;
    }
}
