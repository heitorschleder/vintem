package dev.vintem.payments.card;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/** Card data as received. Only {@code last4} of the number is ever stored. */
public record CardDetails(
        @NotBlank @Pattern(regexp = "\\d{12,19}", message = "must be 12 to 19 digits") String number,
        @Min(1) @Max(12) int expMonth,
        @Min(2000) @Max(2100) int expYear,
        @NotBlank @Pattern(regexp = "\\d{3,4}", message = "must be 3 or 4 digits") String cvc,
        @NotBlank String holderName) {

    public String last4() {
        return number.substring(number.length() - 4);
    }

    @Override
    public String toString() {
        return "CardDetails[last4=" + number.substring(Math.max(0, number.length() - 4)) + "]";
    }
}
