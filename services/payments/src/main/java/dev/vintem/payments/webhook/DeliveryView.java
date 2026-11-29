package dev.vintem.payments.webhook;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonRawValue;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * A delivery as the merchant sees it. {@code payload} is the exact JSON that was (or will be) sent;
 * {@code attempts} is only filled in the detail response.
 */
public record DeliveryView(
        UUID id,
        UUID endpointId,
        UUID eventId,
        String eventType,
        @JsonRawValue String payload,
        DeliveryStatus status,
        int attemptCount,
        Instant nextAttemptAt,
        Integer lastResponseStatus,
        String lastError,
        Instant createdAt,
        Instant completedAt,
        @JsonInclude(JsonInclude.Include.NON_NULL) List<Attempt> attempts) {

    public record Attempt(Instant attemptedAt, Integer responseStatus, String error, int durationMs) {}

    DeliveryView withAttempts(List<Attempt> attempts) {
        return new DeliveryView(id, endpointId, eventId, eventType, payload, status, attemptCount, nextAttemptAt,
                lastResponseStatus, lastError, createdAt, completedAt, attempts);
    }
}
