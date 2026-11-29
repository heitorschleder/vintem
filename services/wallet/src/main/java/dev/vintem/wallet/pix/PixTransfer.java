package dev.vintem.wallet.pix;

import dev.vintem.wallet.holder.Holder;
import java.time.Instant;
import java.util.UUID;

/** A Pix from one holder to another, as stored. */
public record PixTransfer(
        UUID id,
        UUID holderId,
        String senderName,
        UUID senderLedgerAccountId,
        String requestHash,
        Holder recipient,
        String recipientKey,
        long amountMinor,
        String description,
        Status status,
        UUID ledgerEntryId,
        String failureReason,
        Instant createdAt,
        Instant completedAt) {

    public enum Status { PENDING, COMPLETED, FAILED }

    /** Ledger idempotency key: a transfer is posted at most once however often it is retried. */
    public String ledgerKey() {
        return "wallet:transfer:" + id;
    }
}
