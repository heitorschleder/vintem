package dev.vintem.payments.link;

import java.time.Instant;
import java.util.UUID;

/**
 * What anyone holding a link's URL sees: who asks for how much and how to pay it. No merchant id, payment ids,
 * risk data or other links. {@code pix} is the open Pix charge of an OPEN link, once a buyer asked for one.
 * {@code processing} is true while a payment of the OPEN link is being posted (a card capture or a Pix
 * settlement waiting for the ledger): the link turns PAID when it finishes, and nobody else can pay it meanwhile.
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
        boolean processing,
        Pix pix) {

    public record Pix(String copyPaste, Instant expiresAt) {}
}
