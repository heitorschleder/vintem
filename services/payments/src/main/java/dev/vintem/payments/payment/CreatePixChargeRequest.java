package dev.vintem.payments.payment;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.util.UUID;

public record CreatePixChargeRequest(
        @NotNull UUID merchantAccountId,
        @Positive @Max(PaymentLimits.MAX_AMOUNT_MINOR) long amountMinor,
        @NotNull @Pattern(regexp = "[A-Z]{3}", message = "must be an ISO 4217 code") String currency,
        @NotBlank @Size(max = 200) String description,
        @Min(60) @Max(86_400) Integer expiresInSeconds) {

    static final int DEFAULT_EXPIRY_SECONDS = 1800;

    int expirySeconds() {
        return expiresInSeconds == null ? DEFAULT_EXPIRY_SECONDS : expiresInSeconds;
    }
}
