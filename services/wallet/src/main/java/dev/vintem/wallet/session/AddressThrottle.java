package dev.vintem.wallet.session;

import dev.vintem.wallet.error.WalletException;
import io.github.heitorschleder.comporta.Decision;
import io.github.heitorschleder.comporta.RedisRateLimiter;
import io.github.heitorschleder.comporta.SlidingWindow;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

/**
 * Caps sign-in attempts per client address, so one address cannot try a common password across many CPFs (the
 * per-CPF lockout only sees one attempt on each). Every attempt takes a permit before the password is checked: an
 * address over its budget never learns whether a guess was right.
 */
@Component
public class AddressThrottle {

    private final RedisRateLimiter limiter;
    private final SlidingWindow limit;
    private final MeterRegistry meters;

    public AddressThrottle(RedisRateLimiter limiter, AddressThrottleProperties properties, MeterRegistry meters) {
        this.limiter = limiter;
        this.limit = SlidingWindow.of("sign-in-address", properties.maxAttempts(), properties.window());
        this.meters = meters;
    }

    /**
     * Takes one attempt from {@code clientAddress}'s budget.
     *
     * @throws WalletException {@code too-many-attempts} (429) when the budget is spent
     */
    public void check(String clientAddress) {
        Decision decision = limiter.tryAcquire(limit, "ip:" + clientAddress);
        String outcome = decision.degraded() ? "degraded" : decision.allowed() ? "allowed" : "denied";
        meters.counter("wallet.sign_in.address_throttle", "outcome", outcome).increment();
        if (!decision.allowed()) {
            throw WalletException.tooManyAttemptsFromAddress(decision.retryAfter());
        }
    }
}
