package dev.vintem.wallet.pix;

import dev.vintem.wallet.error.WalletException;
import dev.vintem.wallet.holder.Holder;
import dev.vintem.wallet.holder.HolderRepository;
import dev.vintem.wallet.holder.PixKey;
import dev.vintem.wallet.ledger.LedgerClient;
import dev.vintem.wallet.ledger.LedgerClient.LedgerPosting;
import dev.vintem.wallet.ledger.LedgerRejectedException;
import dev.vintem.wallet.ledger.LedgerUnavailableException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Pix transfers between holders, the payments pattern of ADR 0004: reserve a PENDING transfer under
 * the sender's Idempotency-Key, post one journal entry with the key {@code wallet:transfer:<id>},
 * then mark it COMPLETED. A ledger outage leaves it PENDING; a retry of the same key or
 * {@link PendingTransferResumer} finishes it, and the ledger key makes the money move once.
 */
@Service
public class TransferService {

    public static final String CURRENCY = "BRL";
    static final String LEDGER_DESCRIPTION = "Pix transfer";
    /** {@code failure_reason} of a transfer the ledger refused for a reason other than the balance. */
    static final String LEDGER_REJECTED = "ledger-rejected";

    private static final Logger log = LoggerFactory.getLogger(TransferService.class);
    /** Longer than the ledger client's connect + read timeouts (2 s + 5 s), so a lease never expires mid-call. */
    private static final Duration LEASE = Duration.ofSeconds(30);
    /** How long a retry waits for a concurrent request that is posting the same transfer. */
    private static final Duration WAIT_FOR_OTHER = Duration.ofSeconds(10);
    private static final long POLL_MILLIS = 50;

    /** The transfer and whether it was created by an earlier request with the same key. */
    public record Result(PixTransfer transfer, boolean replayed) {}

    private final TransferRepository transfers;
    private final HolderRepository holders;
    private final LedgerClient ledger;
    private final PixProperties properties;
    private final Clock clock;

    public TransferService(TransferRepository transfers, HolderRepository holders, LedgerClient ledger,
            PixProperties properties, Clock clock) {
        this.transfers = transfers;
        this.holders = holders;
        this.ledger = ledger;
        this.properties = properties;
        this.clock = clock;
    }

    public Result create(Holder sender, String idempotencyKey, CreateTransferRequest request) {
        if (request.amountMinor() > properties.maxTransferMinor()) {
            throw WalletException.limitExceeded(properties.maxTransferMinor());
        }
        String key = PixKey.normalize(request.key());
        Holder recipient = holders.findByKey(key).orElseThrow(() -> WalletException.pixKeyNotFound(key)).holder();
        if (recipient.id().equals(sender.id())) {
            throw WalletException.selfTransfer();
        }
        String description = request.description() == null || request.description().isBlank() ? null : request.description().strip();
        String hash = fingerprint(key, request.amountMinor(), description);
        while (true) {
            UUID id = UUID.randomUUID();
            if (transfers.insertPending(id, sender.id(), idempotencyKey, hash, recipient.id(), key,
                    request.amountMinor(), description, clock.instant())) {
                return new Result(finish(id), false);
            }
            var existing = transfers.findByKey(sender.id(), idempotencyKey);
            if (existing.isEmpty()) {
                // The transfer holding the key failed in between, which released the key: reserve it again.
                continue;
            }
            if (!existing.get().requestHash().equals(hash)) {
                throw WalletException.idempotencyConflict(idempotencyKey);
            }
            return new Result(finish(existing.get().id()), true);
        }
    }

    /** Another holder's transfer is reported as missing, so ids reveal nothing. */
    public PixTransfer get(Holder holder, UUID id) {
        return transfers.findById(id)
                .filter(transfer -> transfer.holderId().equals(holder.id()))
                .orElseThrow(() -> WalletException.transferNotFound(id));
    }

    /** The holder's own transfers in one status, newest first, at most {@code limit}. */
    public List<PixTransfer> list(Holder holder, PixTransfer.Status status, int limit) {
        return transfers.byHolderAndStatus(holder.id(), status, limit);
    }

    /**
     * Posts a PENDING transfer and marks it COMPLETED. Throws {@code LedgerUnavailableException} when
     * the ledger cannot be reached (the transfer stays PENDING), {@code insufficient-balance} or
     * {@code transfer-rejected} when the ledger refuses it (the transfer fails and its key is
     * released). Returns false without posting when the transfer is finished or another caller is
     * posting it right now.
     */
    public boolean complete(UUID id) {
        if (!transfers.acquireLease(id, clock.instant(), LEASE)) {
            return false;
        }
        PixTransfer transfer = transfers.findById(id).orElseThrow();
        UUID entryId;
        try {
            entryId = ledger.post(transfer.ledgerKey(), LEDGER_DESCRIPTION, List.of(
                    new LedgerPosting(transfer.senderLedgerAccountId(), "DEBIT", transfer.amountMinor(), CURRENCY),
                    new LedgerPosting(transfer.recipient().ledgerAccountId(), "CREDIT", transfer.amountMinor(), CURRENCY)));
        } catch (WalletException refused) {
            transfers.fail(id, refused.slug());
            throw refused;
        } catch (LedgerRejectedException rejected) {
            log.error("ledger rejected transfer {}; marking it FAILED", id, rejected);
            transfers.fail(id, LEDGER_REJECTED);
            throw WalletException.transferRejected();
        } catch (RuntimeException unavailable) {
            transfers.releaseLease(id);
            throw unavailable;
        }
        transfers.complete(id, entryId, clock.instant());
        return true;
    }

    /** Completes the transfer, or waits briefly for the request that is completing it. */
    private PixTransfer finish(UUID id) {
        long deadline = System.nanoTime() + WAIT_FOR_OTHER.toNanos();
        while (true) {
            complete(id);
            PixTransfer transfer = transfers.findById(id).orElseThrow();
            switch (transfer.status()) {
                case COMPLETED -> {
                    return transfer;
                }
                case FAILED -> throw switch (transfer.failureReason()) {
                    case "insufficient-balance" -> WalletException.insufficientBalance();
                    case LEDGER_REJECTED -> WalletException.transferRejected();
                    default -> new IllegalStateException("transfer " + id + " failed: " + transfer.failureReason());
                };
                case PENDING -> {
                    if (System.nanoTime() > deadline) {
                        throw new LedgerUnavailableException("transfer " + id + " is still being posted by another request", null);
                    }
                    pause();
                }
            }
        }
    }

    private static void pause() {
        try {
            Thread.sleep(POLL_MILLIS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new LedgerUnavailableException("interrupted while waiting for the ledger", e);
        }
    }

    /** SHA-256 over the length-prefixed request fields, to detect a key reused for another request. */
    private static String fingerprint(String key, long amountMinor, String description) {
        var canonical = new StringBuilder();
        for (String field : new String[] {key, Long.toString(amountMinor), description == null ? "" : description}) {
            canonical.append(field.length()).append(':').append(field);
        }
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(canonical.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required by every Java platform", e);
        }
    }
}
