package dev.vintem.payments.payment;

import java.time.Instant;
import java.util.UUID;

/** One money-moving step of a payment as the API shows it (capture, Pix settlement, refund). */
public record OperationView(
        UUID id,
        PaymentOperation.Type type,
        long amountMinor,
        PaymentOperation.Status status,
        String failureReason,
        Instant createdAt,
        Instant completedAt) {}
