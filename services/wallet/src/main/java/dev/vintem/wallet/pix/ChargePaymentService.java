package dev.vintem.wallet.pix;

import dev.vintem.pix.BrCode;
import dev.vintem.wallet.error.WalletException;
import dev.vintem.wallet.holder.Holder;
import dev.vintem.wallet.payments.PaymentsClient;
import dev.vintem.wallet.payments.PaymentsRejectedException;
import dev.vintem.wallet.payments.PaymentsUnavailableException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.util.HexFormat;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * A holder paying a merchant's Pix charge (ADR 0019), the transfer pattern of ADR 0011 with payments
 * in place of the ledger: reserve a PENDING row under the holder's Idempotency-Key, ask payments to
 * settle the charge from the holder's wallet with the row's reference, then mark it COMPLETED.
 * Payments moves the money in one journal entry and answers a retry with the same reference from
 * what it already did, so an outage or a lost response never debits twice.
 */
@Service
public class ChargePaymentService {

    /** {@code failure_reason} of a payment payments refused for a reason no retry fixes. */
    static final String PAYMENTS_REJECTED = "payments-rejected";

    private static final Logger log = LoggerFactory.getLogger(ChargePaymentService.class);
    /** Longer than the payments client's connect + read timeouts (2 s + 10 s). */
    private static final Duration LEASE = Duration.ofSeconds(30);
    /** How long a retry waits for a concurrent request that is paying the same charge. */
    private static final Duration WAIT_FOR_OTHER = Duration.ofSeconds(10);
    private static final long POLL_MILLIS = 50;

    public record Result(ChargePayment payment, boolean replayed) {}

    private final ChargePaymentRepository payments;
    private final PaymentsClient client;
    private final ChargeCodes codes;
    private final PixProperties properties;
    private final Clock clock;

    public ChargePaymentService(ChargePaymentRepository payments, PaymentsClient client, ChargeCodes codes,
            PixProperties properties, Clock clock) {
        this.payments = payments;
        this.client = client;
        this.codes = codes;
        this.properties = properties;
        this.clock = clock;
    }

    public Result create(Holder holder, String idempotencyKey, String copyPaste) {
        BrCode.Parsed code;
        try {
            code = BrCode.parse(copyPaste.strip());
        } catch (IllegalArgumentException e) {
            throw WalletException.invalidPixCode(e.getMessage());
        }
        if (!codes.isCharge(code)) {
            throw WalletException.validation("this code pays a person, not a merchant's charge; send it with POST /pix/transfers");
        }
        String hash = fingerprint(code.txid());
        // A replay first: once paid, payments reports the charge as PAID and the checks below would refuse it.
        var existing = payments.findByKey(holder.id(), idempotencyKey);
        if (existing.isPresent()) {
            return replay(existing.get(), idempotencyKey, hash);
        }
        PaymentsClient.Charge charge = codes.lookUp(code);
        switch (charge.status()) {
            case "PENDING" -> { }
            case "EXPIRED" -> throw WalletException.chargeExpired();
            case "PAID", "PARTIALLY_REFUNDED", "REFUNDED" -> throw WalletException.chargeAlreadyPaid();
            default -> throw WalletException.chargeNotPayable();
        }
        if (charge.amountMinor() > properties.maxTransferMinor()) {
            throw WalletException.limitExceeded(properties.maxTransferMinor());
        }
        while (true) {
            UUID id = UUID.randomUUID();
            if (payments.insertPending(id, holder.id(), idempotencyKey, hash, charge.txid(), charge.paymentId(),
                    charge.merchantName(), charge.amountMinor(), clock.instant())) {
                return new Result(finish(id), false);
            }
            var holding = payments.findByKey(holder.id(), idempotencyKey);
            if (holding.isPresent()) {
                return replay(holding.get(), idempotencyKey, hash);
            }
            // The payment holding the key failed in between, which released the key: reserve it again.
        }
    }

    /** Another holder's payment is reported as missing, so ids reveal nothing. */
    public ChargePayment get(Holder holder, UUID id) {
        return payments.findById(id)
                .filter(payment -> payment.holderId().equals(holder.id()))
                .orElseThrow(() -> WalletException.chargePaymentNotFound(id));
    }

    /**
     * Asks payments to settle a PENDING payment and marks it COMPLETED. Throws {@code
     * PaymentsUnavailableException} when payments cannot say (the payment stays PENDING), and the
     * refusal as a {@link WalletException} when payments refuses (the payment fails and its key is
     * released). Returns false without calling payments when the payment is finished or another caller
     * is paying it right now.
     */
    public boolean complete(UUID id) {
        if (!payments.acquireLease(id, clock.instant(), LEASE)) {
            return false;
        }
        ChargePayment payment = payments.findById(id).orElseThrow();
        PaymentsClient.Paid paid;
        try {
            paid = client.pay(payment.txid(), payment.payerAccountId(), payment.payerReference());
        } catch (WalletException refused) {
            payments.fail(id, refused.slug());
            throw refused;
        } catch (PaymentsRejectedException rejected) {
            log.error("payments rejected charge payment {}; marking it FAILED", id, rejected);
            payments.fail(id, PAYMENTS_REJECTED);
            throw WalletException.chargePaymentRejected();
        } catch (RuntimeException unavailable) {
            payments.releaseLease(id);
            throw unavailable;
        }
        payments.complete(id, paid.ledgerEntryId(), clock.instant());
        return true;
    }

    private Result replay(ChargePayment existing, String idempotencyKey, String hash) {
        if (!existing.requestHash().equals(hash)) {
            throw WalletException.idempotencyConflict(idempotencyKey);
        }
        return new Result(finish(existing.id()), true);
    }

    /** Completes the payment, or waits briefly for the request that is completing it. */
    private ChargePayment finish(UUID id) {
        long deadline = System.nanoTime() + WAIT_FOR_OTHER.toNanos();
        while (true) {
            complete(id);
            ChargePayment payment = payments.findById(id).orElseThrow();
            switch (payment.status()) {
                case COMPLETED -> {
                    return payment;
                }
                case FAILED -> throw failure(payment);
                case PENDING -> {
                    if (System.nanoTime() > deadline) {
                        throw new PaymentsUnavailableException("charge payment " + id + " is still being paid by another request", null);
                    }
                    pause();
                }
            }
        }
    }

    /** The error a waiting request reports for a payment another request saw fail. */
    private static WalletException failure(ChargePayment payment) {
        return switch (payment.failureReason()) {
            case "insufficient-balance" -> WalletException.insufficientBalanceForCharge();
            case "charge-expired" -> WalletException.chargeExpired();
            case "charge-already-paid" -> WalletException.chargeAlreadyPaid();
            case "charge-payment-in-progress" -> WalletException.chargePaymentInProgress();
            case "charge-not-found" -> WalletException.chargeNotFound();
            case PAYMENTS_REJECTED -> WalletException.chargePaymentRejected();
            default -> WalletException.chargeNotPayable();
        };
    }

    private static void pause() {
        try {
            Thread.sleep(POLL_MILLIS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new PaymentsUnavailableException("interrupted while waiting for payments", e);
        }
    }

    private static String fingerprint(String txid) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(("charge:" + txid).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required by every Java platform", e);
        }
    }
}
