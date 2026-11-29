package dev.vintem.payments.payment;

import dev.vintem.payments.card.CardDetails;
import dev.vintem.payments.card.Luhn;
import dev.vintem.payments.card.SandboxCardProcessor;
import dev.vintem.payments.error.PaymentException;
import dev.vintem.payments.idempotency.IdempotencyStore;
import dev.vintem.payments.idempotency.IdempotencyStore.Claim;
import dev.vintem.payments.idempotency.IdempotentResponse;
import dev.vintem.payments.ledger.LedgerClient;
import dev.vintem.payments.outbox.OutboxRepository;
import dev.vintem.payments.pix.BrCode;
import dev.vintem.payments.pix.PixProperties;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Payment use cases. Requests that only change payment state run in one transaction. Requests that
 * move money run in three steps: reserve a PENDING operation (transaction 1), post it to the ledger,
 * apply it ({@link OperationCompleter}, transaction 2).
 */
@Service
public class PaymentService {

    private static final String CURRENCY = "BRL";
    private static final ZoneId CARD_EXPIRY_ZONE = ZoneId.of("America/Sao_Paulo");
    private static final String TXID_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
    private static final int TXID_LENGTH = 25;

    private final PaymentRepository payments;
    private final OperationRepository operations;
    private final OperationCompleter completer;
    private final IdempotencyStore idempotency;
    private final OutboxRepository outbox;
    private final LedgerClient ledger;
    private final SandboxCardProcessor cardProcessor;
    private final PixProperties pix;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    public PaymentService(PaymentRepository payments, OperationRepository operations, OperationCompleter completer,
            IdempotencyStore idempotency, OutboxRepository outbox, LedgerClient ledger,
            SandboxCardProcessor cardProcessor, PixProperties pix, TransactionTemplate tx, Clock clock) {
        this.payments = payments;
        this.operations = operations;
        this.completer = completer;
        this.idempotency = idempotency;
        this.outbox = outbox;
        this.ledger = ledger;
        this.cardProcessor = cardProcessor;
        this.pix = pix;
        this.tx = tx;
        this.clock = clock;
    }

    public PaymentResponse get(UUID id) {
        return PaymentResponse.of(payments.findById(id).orElseThrow(() -> PaymentException.paymentNotFound(id.toString())),
                clock.instant());
    }

    public IdempotentResponse createCard(String key, CreateCardPaymentRequest request) {
        CardDetails card = request.card();
        if (!Luhn.isValid(card.number())) {
            throw PaymentException.validation("card.number fails the Luhn check");
        }
        checkMerchant(request.merchantAccountId(), request.currency());
        String hash = idempotency.fingerprint("POST /payments/card", request.fingerprintView());
        return stateChange(key, hash, () -> {
            Instant now = clock.instant();
            var authorization = cardProcessor.authorize(card, YearMonth.from(now.atZone(CARD_EXPIRY_ZONE)));
            var payment = new Payment(UUID.randomUUID(), PaymentMethod.CARD,
                    authorization.approved() ? PaymentStatus.AUTHORIZED : PaymentStatus.DECLINED,
                    request.merchantAccountId(), request.amountMinor(), request.currency(), 0, 0, request.description(),
                    authorization.last4(), authorization.declineReason(), null, null, null, now, now);
            payments.insert(payment);
            PaymentResponse response = PaymentResponse.of(payment, now);
            outbox.append(authorization.approved() ? "payment.authorized" : "payment.declined", response, now, Map.of());
            return idempotency.complete(key, 201, response);
        });
    }

    public IdempotentResponse createPix(String key, CreatePixChargeRequest request) {
        checkMerchant(request.merchantAccountId(), request.currency());
        String hash = idempotency.fingerprint("POST /payments/pix", request);
        return stateChange(key, hash, () -> {
            Instant now = clock.instant();
            String txid = newTxid();
            var payment = new Payment(UUID.randomUUID(), PaymentMethod.PIX, PaymentStatus.PENDING,
                    request.merchantAccountId(), request.amountMinor(), request.currency(), 0, 0, request.description(),
                    null, null, txid, BrCode.payload(pix.key(), pix.merchantName(), pix.city(), request.amountMinor(), txid),
                    now.plusSeconds(request.expirySeconds()), now, now);
            payments.insert(payment);
            PaymentResponse response = PaymentResponse.of(payment, now);
            outbox.append("payment.pending", response, now, Map.of());
            return idempotency.complete(key, 201, response);
        });
    }

    public IdempotentResponse voidAuthorization(UUID paymentId, String key) {
        String hash = idempotency.fingerprint("POST /payments/" + paymentId + "/void", Map.of());
        return stateChange(key, hash, () -> {
            Payment payment = lock(paymentId);
            if (payment.status() != PaymentStatus.AUTHORIZED || !operations.pendingOf(paymentId).isEmpty()) {
                throw PaymentException.invalidState(paymentId, payment.status(), "voided");
            }
            Instant now = clock.instant();
            payments.update(paymentId, PaymentStatus.VOIDED, 0, 0, now);
            PaymentResponse response = PaymentResponse.of(payments.findById(paymentId).orElseThrow(), now);
            outbox.append("payment.voided", response, now, Map.of());
            return idempotency.complete(key, 200, response);
        });
    }

    public IdempotentResponse capture(UUID paymentId, String key, CaptureRequest request) {
        String hash = idempotency.fingerprint("POST /payments/" + paymentId + "/capture", request);
        return moneyMovement(key, hash, () -> {
            Payment payment = lock(paymentId);
            if (payment.method() != PaymentMethod.CARD || payment.status() != PaymentStatus.AUTHORIZED
                    || !operations.pendingOf(paymentId).isEmpty()) {
                throw PaymentException.invalidState(paymentId, payment.status(), "captured");
            }
            long amount = request.amountMinor() == null ? payment.amountMinor() : request.amountMinor();
            if (amount > payment.amountMinor()) {
                throw PaymentException.amountExceedsAvailable(amount, payment.amountMinor());
            }
            return operations.insertPending(paymentId, PaymentOperation.Type.CAPTURE, amount, clock.instant());
        });
    }

    public IdempotentResponse refund(UUID paymentId, String key, RefundRequest request) {
        String hash = idempotency.fingerprint("POST /payments/" + paymentId + "/refunds", request);
        return moneyMovement(key, hash, () -> {
            Payment payment = lock(paymentId);
            boolean refundable = switch (payment.status()) {
                case CAPTURED, PAID, PARTIALLY_REFUNDED -> true;
                default -> false;
            };
            if (!refundable) {
                throw PaymentException.invalidState(paymentId, payment.status(), "refunded");
            }
            long reserved = operations.pendingOf(paymentId).stream()
                    .filter(op -> op.type() == PaymentOperation.Type.REFUND)
                    .mapToLong(PaymentOperation::amountMinor)
                    .sum();
            long available = payment.capturedMinor() - payment.refundedMinor() - reserved;
            if (request.amountMinor() > available) {
                throw PaymentException.amountExceedsAvailable(request.amountMinor(), available);
            }
            return operations.insertPending(paymentId, PaymentOperation.Type.REFUND, request.amountMinor(), clock.instant());
        });
    }

    /**
     * The sandbox payer's bank paying a Pix charge. Keyed by txid instead of an Idempotency-Key: a
     * charge settles once, and paying a charge whose settlement is still PENDING resumes it.
     */
    public PaymentResponse payPix(String txid) {
        UUID operationId = tx.execute(status -> {
            Payment payment = payments.lockByTxid(txid).orElseThrow(() -> PaymentException.paymentNotFound("with txid " + txid));
            var pending = operations.pendingOf(payment.id());
            if (!pending.isEmpty()) {
                return pending.getFirst().id();
            }
            Instant now = clock.instant();
            if (payment.statusAt(now) == PaymentStatus.EXPIRED) {
                throw PaymentException.pixChargeExpired(payment.id());
            }
            if (payment.status() != PaymentStatus.PENDING) {
                throw PaymentException.invalidState(payment.id(), payment.status(), "paid");
            }
            return operations.insertPending(payment.id(), PaymentOperation.Type.PIX_SETTLEMENT, payment.amountMinor(), now).id();
        });
        completer.complete(operationId);
        PaymentOperation operation = operations.findById(operationId).orElseThrow();
        return get(operation.paymentId());
    }

    /** One transaction: claim the key, do the work, store the response. */
    private IdempotentResponse stateChange(String key, String hash, Supplier<IdempotentResponse> work) {
        return tx.execute(status -> switch (idempotency.claim(key, hash)) {
            case Claim.New ignored -> work.get();
            case Claim.Replay replay -> replay.response();
            case Claim.InProgress ignored -> throw PaymentException.idempotencyInProgress(key);
        });
    }

    /**
     * Claims the key and reserves the operation in one transaction, then completes the operation.
     * A retry of a key whose operation is still PENDING (ledger was down) resumes that operation.
     */
    private IdempotentResponse moneyMovement(String key, String hash, Supplier<PaymentOperation> reserve) {
        record Start(UUID operationId, IdempotentResponse replay, boolean resumed) {}
        Start start = tx.execute(status -> switch (idempotency.claim(key, hash)) {
            case Claim.New ignored -> {
                PaymentOperation operation = reserve.get();
                idempotency.attachOperation(key, operation.id());
                yield new Start(operation.id(), null, false);
            }
            case Claim.Replay replay -> new Start(null, replay.response(), true);
            case Claim.InProgress inProgress -> {
                if (inProgress.operationId() == null) {
                    throw PaymentException.idempotencyInProgress(key);
                }
                yield new Start(inProgress.operationId(), null, true);
            }
        });
        if (start.replay() != null) {
            return start.replay();
        }
        completer.complete(start.operationId());
        IdempotentResponse stored = idempotency.find(key).orElseThrow(() -> PaymentException.idempotencyInProgress(key));
        return new IdempotentResponse(stored.status(), stored.body(), start.resumed());
    }

    private Payment lock(UUID paymentId) {
        return payments.lockById(paymentId).orElseThrow(() -> PaymentException.paymentNotFound(paymentId.toString()));
    }

    private void checkMerchant(UUID merchantAccountId, String currency) {
        if (!CURRENCY.equals(currency)) {
            throw PaymentException.unsupportedCurrency(currency);
        }
        boolean valid = ledger.account(merchantAccountId)
                .filter(account -> account.type().equals("LIABILITY") && account.currency().equals(CURRENCY))
                .isPresent();
        if (!valid) {
            throw PaymentException.merchantAccountInvalid(merchantAccountId);
        }
    }

    private String newTxid() {
        var txid = new StringBuilder(TXID_LENGTH);
        for (int i = 0; i < TXID_LENGTH; i++) {
            txid.append(TXID_ALPHABET.charAt(random.nextInt(TXID_ALPHABET.length())));
        }
        return txid.toString();
    }
}
