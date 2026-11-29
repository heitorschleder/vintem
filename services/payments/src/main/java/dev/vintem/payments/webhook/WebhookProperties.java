package dev.vintem.payments.webhook;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** {@code vintem.payments.webhooks} in payments.yml. */
@ConfigurationProperties("vintem.payments.webhooks")
public record WebhookProperties(
        int maxAttempts,
        Duration baseDelay,
        Duration maxDelay,
        Duration lease,
        int batchSize,
        Duration connectTimeout,
        Duration requestTimeout) {}
