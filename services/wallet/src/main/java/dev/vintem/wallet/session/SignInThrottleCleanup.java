package dev.vintem.wallet.session;

import java.time.Clock;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Deletes throttle rows that are not locked and whose last failure is older than the idle time, so the table
 * does not keep one row per CPF ever typed. A deleted row holds nothing worth keeping: the next sign-in for
 * the document creates a fresh one with no failures.
 */
@Component
public class SignInThrottleCleanup {

    private static final Logger log = LoggerFactory.getLogger(SignInThrottleCleanup.class);

    private final SignInThrottleRepository throttle;
    private final ThrottleRetentionProperties properties;
    private final Clock clock;

    public SignInThrottleCleanup(SignInThrottleRepository throttle, ThrottleRetentionProperties properties, Clock clock) {
        this.throttle = throttle;
        this.properties = properties;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${vintem.wallet.throttle-retention.interval}")
    void run() {
        int deleted = prune();
        if (deleted > 0) {
            log.info("deleted {} idle sign-in throttle rows", deleted);
        }
    }

    /** Deletes idle rows in batches; returns how many. */
    public int prune() {
        Instant now = clock.instant();
        Instant failedBefore = now.minus(properties.idle());
        int total = 0;
        int deleted;
        do {
            deleted = throttle.deleteIdle(now, failedBefore, properties.batchSize());
            total += deleted;
        } while (deleted == properties.batchSize());
        return total;
    }
}
