package dev.vintem.wallet.session;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * When an idle {@code sign_in_throttle} row is deleted (ADR 0017).
 *
 * @param idle time since the document's last failed sign-in after which an unlocked row is deleted
 * @param interval pause between two runs of the cleanup
 * @param batchSize rows deleted per statement
 */
@ConfigurationProperties("vintem.wallet.throttle-retention")
public record ThrottleRetentionProperties(Duration idle, Duration interval, int batchSize) {

    public ThrottleRetentionProperties {
        if (idle == null || idle.isZero() || idle.isNegative()) {
            throw new IllegalArgumentException("vintem.wallet.throttle-retention.idle must be a positive duration");
        }
        if (interval == null || interval.isZero() || interval.isNegative()) {
            throw new IllegalArgumentException("vintem.wallet.throttle-retention.interval must be a positive duration");
        }
        if (batchSize < 1) {
            throw new IllegalArgumentException("vintem.wallet.throttle-retention.batch-size must be at least 1");
        }
    }
}
