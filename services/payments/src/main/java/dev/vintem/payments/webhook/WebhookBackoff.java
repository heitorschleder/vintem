package dev.vintem.payments.webhook;

import java.time.Duration;

/** Exponential backoff: {@code base × 2^(attempt−1)}, capped at {@code max}, then scaled by a jitter factor. */
public class WebhookBackoff {

    private final Duration base;
    private final Duration max;

    public WebhookBackoff(Duration base, Duration max) {
        this.base = base;
        this.max = max;
    }

    /**
     * @param attempt the attempt that just failed, from 1
     * @param jitter  a factor around 1.0 (the dispatcher draws it from [0.8, 1.2)) so retries of many
     *                deliveries that failed together do not all hit the receiver at the same instant
     */
    public Duration delayAfter(int attempt, double jitter) {
        int doublings = Math.min(attempt - 1, 30);
        Duration delay = base.multipliedBy(1L << doublings);
        if (delay.compareTo(max) > 0) {
            delay = max;
        }
        return Duration.ofMillis(Math.round(delay.toMillis() * jitter));
    }
}
