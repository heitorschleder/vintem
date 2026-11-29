package dev.vintem.payments.payment;

import java.util.UUID;

/** One money-moving step of a payment. {@link #ledgerKey()} makes the ledger posting idempotent. */
public record PaymentOperation(UUID id, UUID paymentId, Type type, long amountMinor, Status status) {

    public enum Type {
        CAPTURE,
        PIX_SETTLEMENT,
        REFUND
    }

    public enum Status {
        PENDING,
        SUCCEEDED,
        FAILED
    }

    public String ledgerKey() {
        return "payments:" + id;
    }
}
