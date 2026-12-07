package dev.vintem.payments.payment;

import java.util.UUID;

/**
 * One money-moving step of a payment. {@link #ledgerKey()} makes the ledger posting idempotent.
 * {@code payerAccountId} and {@code payerReference} are set for a Pix settlement paid from a Vintém
 * wallet (ADR 0019); a refund of such a charge carries only {@code payerAccountId}, the wallet it
 * credits (ADR 0020). {@code ledgerEntryId} is set once the operation succeeded.
 */
public record PaymentOperation(UUID id, UUID paymentId, Type type, long amountMinor, Status status,
        UUID payerAccountId, String payerReference, UUID ledgerEntryId) {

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

    /** Whether this operation belongs to the payer that sent {@code reference} (null: the sandbox bank). */
    public boolean paidBy(String reference) {
        return java.util.Objects.equals(payerReference, reference);
    }
}
