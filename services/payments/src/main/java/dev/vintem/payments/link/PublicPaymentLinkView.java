package dev.vintem.payments.link;

import java.time.Instant;
import java.util.UUID;

/**
 * What anyone holding a link's URL sees: who asks for how much and how to pay it. No merchant id, payment ids,
 * risk data or other links. {@code pix} is the open Pix charge of an OPEN link, once a buyer asked for one.
 */
public record PublicPaymentLinkView(
        UUID id,
        String merchantName,
        long amountMinor,
        String currency,
        String description,
        PaymentLinkStatus status,
        Instant expiresAt,
        Instant paidAt,
        Pix pix) {

    public record Pix(String copyPaste, Instant expiresAt) {}
}
