package dev.vintem.payments.payment;

import dev.vintem.payments.error.PaymentException;
import dev.vintem.payments.idempotency.IdempotencyStore;
import dev.vintem.payments.ledger.LedgerClient;
import dev.vintem.payments.ledger.LedgerClient.LedgerPosting;
import dev.vintem.payments.ledger.LedgerProperties;
import dev.vintem.payments.outbox.OutboxRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Finishes a PENDING operation: posts it to the ledger with the operation's own idempotency key,
 * then applies it to the payment, queues the event and stores the response for the waiting
 * idempotency key, all in one transaction. Safe to call any number of times, from any thread.
 */
@Component
public class OperationCompleter {

    private final OperationRepository operations;
    private final PaymentRepository payments;
    private final IdempotencyStore idempotency;
    private final OutboxRepository outbox;
    private final LedgerClient ledger;
    private final LedgerProperties ledgerAccounts;
    private final TransactionTemplate tx;
    private final Clock clock;

    public OperationCompleter(OperationRepository operations, PaymentRepository payments, IdempotencyStore idempotency,
            OutboxRepository outbox, LedgerClient ledger, LedgerProperties ledgerAccounts, TransactionTemplate tx,
            Clock clock) {
        this.operations = operations;
        this.payments = payments;
        this.idempotency = idempotency;
        this.outbox = outbox;
        this.ledger = ledger;
        this.ledgerAccounts = ledgerAccounts;
        this.tx = tx;
        this.clock = clock;
    }

    /**
     * Throws {@code LedgerUnavailableException} when the ledger cannot be reached (the operation stays
     * PENDING) and {@code insufficient-balance} when the ledger refuses a refund (the operation fails
     * and its idempotency key is released).
     */
    public void complete(UUID operationId) {
        PaymentOperation operation = operations.findById(operationId).orElseThrow();
        if (operation.status() != PaymentOperation.Status.PENDING) {
            return;
        }
        Payment payment = payments.findById(operation.paymentId()).orElseThrow();
        try {
            ledger.post(operation.ledgerKey(), describe(operation, payment), postings(operation, payment));
        } catch (PaymentException refused) {
            tx.executeWithoutResult(status -> {
                PaymentOperation locked = operations.lockById(operationId).orElseThrow();
                if (locked.status() == PaymentOperation.Status.PENDING) {
                    operations.finish(operationId, PaymentOperation.Status.FAILED, refused.slug(), clock.instant());
                    idempotency.releaseOperation(operationId);
                }
            });
            throw refused;
        }
        tx.executeWithoutResult(status -> apply(operationId));
    }

    private void apply(UUID operationId) {
        PaymentOperation operation = operations.lockById(operationId).orElseThrow();
        if (operation.status() != PaymentOperation.Status.PENDING) {
            return; // a concurrent call finished it first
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
        operations.finish(operationId, PaymentOperation.Status.SUCCEEDED, null, now);
        payments.update(payment.id(), next, captured, refunded, now);
        PaymentResponse response = PaymentResponse.of(payments.findById(payment.id()).orElseThrow(), now);
        outbox.append(event, response, now, extra);
        idempotency.completeOperation(operationId, 200, response);
    }

    private List<LedgerPosting> postings(PaymentOperation operation, Payment payment) {
        UUID clearing = payment.method() == PaymentMethod.CARD
                ? ledgerAccounts.cardClearingAccount()
                : ledgerAccounts.pixClearingAccount();
        UUID merchant = payment.merchantAccountId();
        long amount = operation.amountMinor();
        String currency = payment.currency();
        boolean moneyIn = operation.type() != PaymentOperation.Type.REFUND;
        return List.of(
                new LedgerPosting(moneyIn ? clearing : merchant, "DEBIT", amount, currency),
                new LedgerPosting(moneyIn ? merchant : clearing, "CREDIT", amount, currency));
    }

    private static String describe(PaymentOperation operation, Payment payment) {
        String what = switch (operation.type()) {
            case CAPTURE -> "Card capture";
            case PIX_SETTLEMENT -> "Pix received";
            case REFUND -> payment.method() == PaymentMethod.CARD ? "Card refund" : "Pix refund";
        };
        return what + " for payment " + payment.id();
    }
}
