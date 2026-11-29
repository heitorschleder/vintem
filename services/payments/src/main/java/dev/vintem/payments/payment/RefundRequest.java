package dev.vintem.payments.payment;

import jakarta.validation.constraints.Positive;

public record RefundRequest(@Positive long amountMinor) {}
