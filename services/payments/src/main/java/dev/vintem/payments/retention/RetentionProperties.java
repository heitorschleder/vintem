package dev.vintem.payments.retention;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * How long payments keeps finished idempotency records and published outbox rows (ADR 0017).
 *
 * @param idempotency age after which a finished ({@code DONE}) key is deleted; a later request with that key is new
 * @param outbox age, counted from publication, after which a published outbox row is deleted
 * @param interval pause between two runs of the job
 * @param batchSize rows deleted per statement, so a large backlog never holds one long delete
 */
@ConfigurationProperties("vintem.payments.retention")
public record RetentionProperties(Duration idempotency, Duration outbox, Duration interval, int batchSize) {

    public RetentionProperties {
        requirePositive(idempotency, "idempotency");
        requirePositive(outbox, "outbox");
        requirePositive(interval, "interval");
        if (batchSize < 1) {
            throw new IllegalArgumentException("vintem.payments.retention.batch-size must be at least 1");
        }
    }

    private static void requirePositive(Duration value, String name) {
        if (value == null || value.isZero() || value.isNegative()) {
            throw new IllegalArgumentException("vintem.payments.retention." + name + " must be a positive duration");
        }
    }
}
