package dev.vintem.wallet.session;

import io.github.heitorschleder.comporta.Decision;
import io.github.heitorschleder.comporta.RedisRateLimiter;
import io.github.heitorschleder.comporta.SlidingWindow;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Opens the limiter's Redis connection before the first sign-in. comporta connects on first use, and while one
 * thread connects every other caller is let through (fail open), so without this a burst of sign-ins right after a
 * start would skip the address limit. One permit on a key no client uses is the only way in through its API.
 */
@Component
class RateLimiterWarmUp {

    private static final Logger log = LoggerFactory.getLogger(RateLimiterWarmUp.class);
    private static final SlidingWindow WARM_UP = SlidingWindow.of("warm-up", 1, Duration.ofSeconds(1));

    private final RedisRateLimiter limiter;

    RateLimiterWarmUp(RedisRateLimiter limiter) {
        this.limiter = limiter;
    }

    @EventListener(ApplicationReadyEvent.class)
    void connect() {
        Decision decision = limiter.tryAcquire(WARM_UP, "startup");
        if (decision.degraded()) {
            // Not fatal: sign-in works without Redis under the per-CPF lockout, and the limiter keeps retrying.
            log.warn("Redis for the sign-in address limit is unreachable at startup; attempts go through until it is up");
        }
    }
}
