package dev.vintem.payments.link;

import dev.vintem.payments.payment.PaymentLimits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.time.Instant;

/** {@code expiresAt} is optional: without it the link stays payable until it is paid. */
public record CreatePaymentLinkRequest(
        @Positive @Max(PaymentLimits.MAX_AMOUNT_MINOR) long amountMinor,
        @NotNull @Pattern(regexp = "[A-Z]{3}", message = "must be an ISO 4217 code") String currency,
        @NotBlank @Size(max = 200) String description,
        Instant expiresAt) {}
