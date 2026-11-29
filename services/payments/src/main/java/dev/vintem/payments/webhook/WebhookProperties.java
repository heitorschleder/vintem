package dev.vintem.payments.webhook;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * {@code vintem.payments.webhooks} in payments.yml. {@code requestTimeout} bounds a whole send,
 * from connecting to the last byte of the response.
 */
@ConfigurationProperties("vintem.payments.webhooks")
public record WebhookProperties(
        int maxAttempts,
        Duration baseDelay,
        Duration maxDelay,
        Duration lease,
        int batchSize,
        Duration connectTimeout,
        Duration requestTimeout) {

    /** Sends in a batch run one after another, so the lease must outlast a batch in which every send times out. */
    public WebhookProperties {
        if (lease.compareTo(requestTimeout.multipliedBy(batchSize)) <= 0) {
            throw new IllegalArgumentException("webhook lease " + lease + " must be longer than batch-size " + batchSize
                    + " x request-timeout " + requestTimeout);
        }
    }
}
