package dev.vintem.payments.payment;

import java.time.Instant;

/**
 * What moved for a merchant in one currency between {@code from} (inclusive) and {@code to} (exclusive).
 * Counts are by creation time; money is by the time the capture, Pix settlement or refund succeeded,
 * so a payment created yesterday and captured today counts in today's volume.
 */
public record PaymentSummary(
        Instant from,
        Instant to,
        String currency,
        long paymentCount,
        long cardApproved,
        long cardDeclined,
        long volumeMinor,
        long refundedMinor,
        long refundCount) {}
