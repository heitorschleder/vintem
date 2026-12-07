package dev.vintem.payments.payment;

import dev.vintem.payments.error.PaymentException;
import dev.vintem.payments.ledger.LedgerRejectedException;
import dev.vintem.payments.merchant.Merchant;
import dev.vintem.payments.merchant.MerchantRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * A Vintém wallet paying a merchant's Pix charge (ADR 0019). The settlement is the same PIX_SETTLEMENT
 * operation the sandbox bank creates, with the payer's ledger account as the debited side, so the
 * charge becomes PAID and {@code payment.captured} is queued exactly as for any other Pix.
 *
 * <p>{@code payerReference} is the wallet's id for one payment attempt. A call with the reference
 * of the pending or succeeded settlement resumes or replays it; any other reference is a different
 * payer and gets a conflict. The payment row lock makes two payers of one charge take turns, so a
 * charge is settled, and a wallet debited, at most once.
 */
@Service
public class WalletChargeService {

    public record Charge(UUID paymentId, String txid, String merchantName, long amountMinor, String currency,
            PaymentStatus status, Instant expiresAt) {}

    public record Paid(UUID paymentId, String txid, String merchantName, long amountMinor, String currency,
            PaymentStatus status, UUID ledgerEntryId) {}

    private final PaymentRepository payments;
    private final OperationRepository operations;
    private final OperationCompleter completer;
    private final MerchantRepository merchants;
    private final TransactionTemplate tx;
    private final Clock clock;

    public WalletChargeService(PaymentRepository payments, OperationRepository operations, OperationCompleter completer,
            MerchantRepository merchants, TransactionTemplate tx, Clock clock) {
        this.payments = payments;
        this.operations = operations;
        this.completer = completer;
        this.merchants = merchants;
        this.tx = tx;
        this.clock = clock;
    }

    public Charge charge(String txid) {
        Payment payment = payments.findByTxid(txid).orElseThrow(() -> PaymentException.paymentNotFound("with txid " + txid));
        return new Charge(payment.id(), txid, merchantName(payment), payment.amountMinor(), payment.currency(),
                payment.statusAt(clock.instant()), payment.pixExpiresAt());
    }

    /**
     * Settles the charge from the payer's wallet. Throws {@code charge-payment-in-progress} when another
     * payer's settlement is pending, {@link SettlementPendingException} when this payer's is being posted
     * by another caller, {@code
     * charge-already-paid}, {@code pix-charge-expired}, {@code insufficient-balance} (the settlement
     * fails and the charge stays payable) and {@code LedgerUnavailableException} (it stays PENDING; a
     * retry with the same reference finishes it).
     */
    public Paid pay(String txid, UUID payerAccountId, String payerReference) {
        UUID operationId = tx.execute(status -> reserve(txid, payerAccountId, payerReference));
        try {
            completer.complete(operationId);
        } catch (LedgerRejectedException rejected) {
            // The settlement is FAILED and no money moved. A 5xx here would have the wallet retry forever.
            throw PaymentException.ledgerRejected();
        }
        PaymentOperation operation = operations.findById(operationId).orElseThrow();
        Payment payment = payments.findById(operation.paymentId()).orElseThrow();
        switch (operation.status()) {
            // Another caller (payments' resumer) holds the lease and is posting it now: the money may still move.
            case PENDING -> throw new SettlementPendingException(payment.id());
            // A concurrent call with the same reference was refused; no money moved.
            case FAILED -> throw PaymentException.invalidState(payment.id(), "a failed settlement", "paid");
            case SUCCEEDED -> { }
        }
        return new Paid(payment.id(), txid, merchantName(payment), payment.amountMinor(), payment.currency(),
                payment.statusAt(clock.instant()), operation.ledgerEntryId());
    }

    private UUID reserve(String txid, UUID payerAccountId, String payerReference) {
        Payment payment = payments.lockByTxid(txid).orElseThrow(() -> PaymentException.paymentNotFound("with txid " + txid));
        if (payerAccountId.equals(payment.merchantAccountId())) {
            throw PaymentException.validation("a merchant cannot pay its own charge");
        }
        // A paid charge is answered first: a refund of it may be PENDING, and a replay of the payment
        // must still get the settlement, not a conflict (ADR 0020).
        var settled = operations.settlementOf(payment.id());
        if (settled.isPresent()) {
            if (settled.get().payerReference() != null && settled.get().paidBy(payerReference)) {
                return settled.get().id();
            }
            throw PaymentException.chargeAlreadyPaid(payment.id());
        }
        var pending = operations.pendingOf(payment.id());
        if (!pending.isEmpty()) {
            PaymentOperation settlement = pending.getFirst();
            if (settlement.payerReference() != null && settlement.paidBy(payerReference)) {
                return settlement.id();
            }
            throw PaymentException.chargePaymentInProgress(payment.id());
        }
        Instant now = clock.instant();
        if (payment.statusAt(now) == PaymentStatus.EXPIRED) {
            throw PaymentException.pixChargeExpired(payment.id());
        }
        if (payment.method() != PaymentMethod.PIX || payment.status() != PaymentStatus.PENDING) {
            throw PaymentException.invalidState(payment.id(), payment.status(), "paid");
        }
        return operations.insertPending(payment.id(), PaymentOperation.Type.PIX_SETTLEMENT, payment.amountMinor(), now,
                payerAccountId, payerReference).id();
    }

    private String merchantName(Payment payment) {
        return merchants.findById(payment.merchantId()).map(Merchant::name).orElseThrow();
    }
}
