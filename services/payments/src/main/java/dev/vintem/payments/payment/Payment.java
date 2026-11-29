package dev.vintem.payments.payment;

import dev.vintem.payments.risk.RiskAssessment;
import java.time.Instant;
import java.util.UUID;

/**
 * A payment as stored. Card numbers never reach this record; only {@code cardLast4} and the keyed
 * {@code cardFingerprint}. {@code risk} is set for card payments only.
 */
public record Payment(
        UUID id,
        PaymentMethod method,
        PaymentStatus status,
        UUID merchantId,
        UUID merchantAccountId,
        long amountMinor,
        String currency,
        long capturedMinor,
        long refundedMinor,
        String description,
        String cardLast4,
        String declineReason,
        String pixTxid,
        String pixCopyPaste,
        Instant pixExpiresAt,
        Instant createdAt,
        Instant updatedAt,
        String cardFingerprint,
        RiskAssessment risk) {

    /** The status a client sees at {@code now}: an unpaid Pix charge past its expiry is EXPIRED. */
    public PaymentStatus statusAt(Instant now) {
        if (status == PaymentStatus.PENDING && pixExpiresAt != null && !now.isBefore(pixExpiresAt)) {
            return PaymentStatus.EXPIRED;
        }
        return status;
    }
}
