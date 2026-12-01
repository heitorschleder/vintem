package dev.vintem.wallet.session;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Sign-in attempts allowed per client address in any {@code window}, shared by every wallet instance through
 * Redis (ADR 0018).
 *
 * @param maxAttempts  attempts per address in any window, successful ones included
 * @param window       the sliding window
 * @param redisUrl     Lettuce URI of the Redis that holds the budgets
 * @param redisTimeout the longest a sign-in waits on Redis before the throttle lets it through
 */
@ConfigurationProperties("vintem.wallet.address-throttle")
public record AddressThrottleProperties(int maxAttempts, Duration window, String redisUrl, Duration redisTimeout) {}
