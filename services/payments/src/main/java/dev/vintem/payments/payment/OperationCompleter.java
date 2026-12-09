package dev.vintem.payments.payment;

import dev.vintem.payments.error.PaymentException;
import dev.vintem.payments.idempotency.IdempotencyStore;
import dev.vintem.payments.ledger.LedgerClient;
import dev.vintem.payments.ledger.LedgerClient.LedgerPosting;
import dev.vintem.payments.ledger.LedgerProperties;
import dev.vintem.payments.ledger.LedgerRejectedException;
import dev.vintem.payments.link.LinkSettlement;
import dev.vintem.payments.merchant.Merchant;
import dev.vintem.payments.merchant.MerchantRepository;
import dev.vintem.payments.outbox.PaymentEvents;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Finishes a PENDING operation: posts it to the ledger with the operation's own idempotency key,
 * then applies it to the payment, queues the event and stores the response for the waiting
 * idempotency key, all in one transaction. Safe to call any number of times, from any thread.
 */
@Component
public class OperationCompleter {

    private static final Logger log = LoggerFactory.getLogger(OperationCompleter.class);
    /** Longer than the ledger client's connect + read timeouts (2 s + 5 s), so a lease never expires mid-call. */
    private static final Duration LEASE = Duration.ofSeconds(30);

    private final OperationRepository operations;
    private final PaymentRepository payments;
    private final IdempotencyStore idempotency;
    private final PaymentEvents outbox;
    private final LedgerClient ledger;
    private final LedgerProperties ledgerAccounts;
    private final TransactionTemplate tx;
    private final MerchantRepository merchants;
    private final Clock clock;
    private final LinkSettlement linkSettlement;

    public OperationCompleter(OperationRepository operations, PaymentRepository payments, IdempotencyStore idempotency,
            PaymentEvents outbox, LedgerClient ledger, LedgerProperties ledgerAccounts, TransactionTemplate tx,
            MerchantRepository merchants, Clock clock, LinkSettlement linkSettlement) {
        this.operations = operations;
        this.payments = payments;
        this.idempotency = idempotency;
        this.outbox = outbox;
        this.ledger = ledger;
        this.ledgerAccounts = ledgerAccounts;
        this.tx = tx;
        this.merchants = merchants;
        this.clock = clock;
        this.linkSettlement = linkSettlement;
    }

    /**
     * Throws {@code LedgerUnavailableException} when the ledger cannot be reached (the operation stays
     * PENDING), {@code insufficient-balance} when the ledger refuses a refund and
     * {@code LedgerRejectedException} when it refuses the entry for any other reason (in both cases
     * the operation fails and its idempotency key is released). Returns without posting when the
     * operation is finished or another caller is posting it right now.
     *
     * @return true when this call finished the operation
     */
    public boolean complete(UUID operationId) {
        if (!tx.execute(status -> operations.acquireLease(operationId, clock.instant(), LEASE))) {
            return false;
        }
        PaymentOperation operation = operations.findById(operationId).orElseThrow();
        Payment payment = payments.findById(operation.paymentId()).orElseThrow();
        UUID entryId;
        try {
            entryId = ledger.post(operation.ledgerKey(), describe(operation, payment), postings(operation, payment));
        } catch (PaymentException refused) {
            fail(operationId, refused.slug());
            // Only a wallet-paid settlement debits someone other than the merchant (ADR 0019); a refund
            // to a wallet debits the merchant, like any refund.
            boolean payerDebited = operation.type() == PaymentOperation.Type.PIX_SETTLEMENT && operation.payerAccountId() != null;
            throw payerDebited && refused.slug().equals("insufficient-balance")
                    ? PaymentException.payerInsufficientBalance()
                    : refused;
        } catch (LedgerRejectedException rejected) {
            log.error("ledger rejected operation {}; marking it FAILED", operationId, rejected);
            fail(operationId, "ledger-rejected");
            throw rejected;
        } catch (RuntimeException unavailable) {
            tx.executeWithoutResult(status -> operations.releaseLease(operationId));
            throw unavailable;
        }
        tx.executeWithoutResult(status -> apply(operationId, entryId));
        return true;
    }

    private void fail(UUID operationId, String reason) {
        tx.executeWithoutResult(status -> {
            operations.finish(operationId, PaymentOperation.Status.FAILED, reason, clock.instant());
            idempotency.releaseOperation(operationId);
        });
    }

    private void apply(UUID operationId, UUID entryId) {
        PaymentOperation operation = operations.lockById(operationId).orElseThrow();
        if (operation.status() != PaymentOperation.Status.PENDING) {
            // Only the lease holder posts and finishes an operation, so this means the lease logic is broken.
            throw new IllegalStateException("operation " + operationId + " is " + operation.status() + " after its ledger post");
        }
        boolean paysPayment = operation.type() != PaymentOperation.Type.REFUND;
        if (paysPayment) {
            // Link before payment, the order every payment-link path takes (ADR 0023).
            linkSettlement.lockLinkOf(operation.paymentId());
        }
        Payment payment = payments.lockById(operation.paymentId()).orElseThrow();
        Instant now = clock.instant();
        long captured = payment.capturedMinor();
        long refunded = payment.refundedMinor();
        PaymentStatus next;
        String event;
        Map<String, Object> extra = Map.of();
        switch (operation.type()) {
            case CAPTURE -> {
                captured = operation.amountMinor();
                next = PaymentStatus.CAPTURED;
                event = "payment.captured";
            }
            case PIX_SETTLEMENT -> {
                captured = operation.amountMinor();
                next = PaymentStatus.PAID;
                event = "payment.captured";
            }
            case REFUND -> {
                refunded += operation.amountMinor();
                next = refunded == captured ? PaymentStatus.REFUNDED : PaymentStatus.PARTIALLY_REFUNDED;
                event = "payment.refunded";
                extra = Map.of("refund", Map.of("id", operation.id(), "amountMinor", operation.amountMinor()));
            }
            default -> throw new IllegalStateException("unknown operation type " + operation.type());
        }
        operations.finish(operationId, PaymentOperation.Status.SUCCEEDED, null, entryId, now);
        payments.update(payment.id(), next, captured, refunded, now);
        PaymentResponse response = PaymentResponse.of(payments.findById(payment.id()).orElseThrow(), now);
        outbox.append(event, response, now, extra);
        if (paysPayment) {
            linkSettlement.paid(response, now);
        }
        idempotency.completeOperation(operationId, 200, response);
    }

    private List<LedgerPosting> postings(PaymentOperation operation, Payment payment) {
        UUID clearing;
        if (operation.payerAccountId() != null) {
            // Paid from a Vintém wallet: the money leaves the payer's wallet, not the Pix rail (ADR 0019),
            // and a refund of it goes back there (ADR 0020).
            clearing = operation.payerAccountId();
        } else {
            clearing = payment.method() == PaymentMethod.CARD
                    ? ledgerAccounts.cardClearingAccount()
                    : ledgerAccounts.pixClearingAccount();
        }
        UUID merchant = payment.merchantAccountId();
        long amount = operation.amountMinor();
        String currency = payment.currency();
        boolean moneyIn = operation.type() != PaymentOperation.Type.REFUND;
        return List.of(
                new LedgerPosting(moneyIn ? clearing : merchant, "DEBIT", amount, currency),
                new LedgerPosting(moneyIn ? merchant : clearing, "CREDIT", amount, currency));
    }

    private String describe(PaymentOperation operation, Payment payment) {
        if (operation.type() == PaymentOperation.Type.REFUND && operation.payerAccountId() != null) {
            // The holder's statement shows this description as the line's title (ADR 0020).
            return "Refund from " + merchants.findById(payment.merchantId()).map(Merchant::name).orElseThrow();
        }
        String what = switch (operation.type()) {
            case CAPTURE -> "Card capture";
            case PIX_SETTLEMENT -> operation.payerAccountId() == null ? "Pix received" : "Pix payment from a Vintém wallet";
            case REFUND -> payment.method() == PaymentMethod.CARD ? "Card refund" : "Pix refund";
        };
        return what + " for payment " + payment.id();
    }
}
