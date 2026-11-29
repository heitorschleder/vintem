package dev.vintem.payments.payment;

public enum PaymentStatus {
    /** Pix charge waiting for the payer. */
    PENDING,
    /** Pix charge settled. */
    PAID,
    AUTHORIZED,
    DECLINED,
    CAPTURED,
    VOIDED,
    PARTIALLY_REFUNDED,
    REFUNDED,
    /** A PENDING Pix charge past its expiry. Derived when read, never stored. */
    EXPIRED
}
