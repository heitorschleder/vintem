package dev.vintem.payments.link;

import java.time.Instant;
import java.util.UUID;

/** The merchant API's JSON shape of a payment link, also carried by the {@code payment_link.paid} event. */
public record PaymentLinkView(
        UUID id,
        String url,
        PaymentLinkStatus status,
        long amountMinor,
        String currency,
        String description,
        Instant expiresAt,
        UUID paymentId,
        Instant paidAt,
        Instant createdAt) {

    public static PaymentLinkView of(PaymentLink link, Instant now, String publicBaseUrl) {
        return new PaymentLinkView(link.id(), publicBaseUrl + link.id(), link.statusAt(now), link.amountMinor(),
                link.currency(), link.description(), link.expiresAt(), link.paymentId(), link.paidAt(), link.createdAt());
    }
}
