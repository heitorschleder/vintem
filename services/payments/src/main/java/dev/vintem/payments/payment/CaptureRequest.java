package dev.vintem.payments.payment;

import jakarta.validation.constraints.Positive;

/** {@code amountMinor} omitted captures the full authorized amount. */
public record CaptureRequest(@Positive Long amountMinor) {}
