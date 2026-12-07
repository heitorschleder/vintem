package dev.vintem.wallet.pix;

import java.time.Instant;
import java.util.UUID;

/** A holder's payment of a merchant's Pix charge (ADR 0019). {@code ledgerEntryId} is set once COMPLETED. */
public record ChargePayment(
        UUID id,
        UUID holderId,
        UUID payerAccountId,
        String requestHash,
        String txid,
        UUID paymentId,
        String merchantName,
        long amountMinor,
        Status status,
        String failureReason,
        UUID ledgerEntryId,
        Instant createdAt,
        Instant completedAt) {

    public enum Status { PENDING, COMPLETED, FAILED }

    /** The reference payments keys the settlement by: a retry with it resumes, never pays twice. */
    public String payerReference() {
        return "wallet:charge-payment:" + id;
    }
}
