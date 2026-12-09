package dev.vintem.payments.link;

/** OPEN and PAID are stored; EXPIRED is an OPEN link read after its {@code expiresAt}. */
public enum PaymentLinkStatus {
    OPEN,
    PAID,
    EXPIRED
}
