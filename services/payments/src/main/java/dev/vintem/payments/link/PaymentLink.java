package dev.vintem.payments.link;

import java.time.Instant;
import java.util.UUID;

/** A payment link as stored. {@code expiresAt} is null for a link that never expires. */
public record PaymentLink(
        UUID id,
        UUID merchantId,
        long amountMinor,
        String currency,
        String description,
        Instant expiresAt,
        PaymentLinkStatus status,
        UUID paymentId,
        Instant paidAt,
        Instant createdAt) {

    /** The status a reader sees at {@code now}: an OPEN link past its expiry is EXPIRED. */
    public PaymentLinkStatus statusAt(Instant now) {
        if (status == PaymentLinkStatus.OPEN && expiresAt != null && !now.isBefore(expiresAt)) {
            return PaymentLinkStatus.EXPIRED;
        }
        return status;
    }
}
