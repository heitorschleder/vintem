package dev.vintem.payments.payment;

import java.time.Instant;
import java.util.UUID;

/** The public JSON shape of a payment, used by the API and by event payloads. */
public record PaymentResponse(
        UUID id,
        PaymentMethod method,
        PaymentStatus status,
        UUID merchantAccountId,
        long amountMinor,
        String currency,
        long capturedMinor,
        long refundedMinor,
        String description,
        String declineReason,
        Card card,
        Pix pix,
        Instant createdAt,
        Instant updatedAt) {

    public record Card(String last4) {}

    public record Pix(String txid, String copyPaste, Instant expiresAt) {}

    public static PaymentResponse of(Payment payment, Instant now) {
        return new PaymentResponse(
                payment.id(),
                payment.method(),
                payment.statusAt(now),
                payment.merchantAccountId(),
                payment.amountMinor(),
                payment.currency(),
                payment.capturedMinor(),
                payment.refundedMinor(),
                payment.description(),
                payment.declineReason(),
                payment.method() == PaymentMethod.CARD ? new Card(payment.cardLast4()) : null,
                payment.method() == PaymentMethod.PIX
                        ? new Pix(payment.pixTxid(), payment.pixCopyPaste(), payment.pixExpiresAt())
                        : null,
                payment.createdAt(),
                payment.updatedAt());
    }
}
