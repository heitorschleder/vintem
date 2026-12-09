package dev.vintem.payments.payment;

public final class PaymentLimits {

    /** R$ 999.999.999,99 — the largest amount a BR Code amount field (12 characters) can carry. */
    public static final long MAX_AMOUNT_MINOR = 99_999_999_999L;

    private PaymentLimits() {}
}
