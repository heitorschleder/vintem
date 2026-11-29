package dev.vintem.payments.payment;

import dev.vintem.payments.card.CardDetails;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public record CreateCardPaymentRequest(
        @Positive @Max(PaymentLimits.MAX_AMOUNT_MINOR) long amountMinor,
        @NotNull @Pattern(regexp = "[A-Z]{3}", message = "must be an ISO 4217 code") String currency,
        @NotBlank @Size(max = 200) String description,
        @NotNull @Valid CardDetails card) {

    /**
     * What the idempotency fingerprint sees: the card number reduced to its last four digits plus the
     * keyed card fingerprint, so another card with the same last four, expiry and holder is a
     * different request. The number itself never enters the hash input.
     */
    Object fingerprintView(String cardFingerprint) {
        var masked = new CardDetails("****" + card.last4(), card.expMonth(), card.expYear(), "***", card.holderName());
        return new FingerprintView(amountMinor, currency, description, masked, cardFingerprint);
    }

    private record FingerprintView(
            long amountMinor, String currency, String description, CardDetails card, String cardFingerprint) {}
}
