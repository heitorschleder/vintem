package dev.vintem.payments.payment;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.vintem.payments.card.CardDetails;
import dev.vintem.payments.card.Luhn;
import dev.vintem.payments.card.SandboxCardProcessor;
import dev.vintem.payments.error.PaymentException;
import dev.vintem.payments.idempotency.IdempotencyStore;
import dev.vintem.payments.idempotency.IdempotencyStore.Claim;
import dev.vintem.payments.idempotency.IdempotentResponse;
import dev.vintem.payments.ledger.LedgerUnavailableException;
import dev.vintem.payments.merchant.Merchant;
import dev.vintem.payments.outbox.PaymentEvents;
import dev.vintem.payments.pix.PixProperties;
import dev.vintem.payments.risk.CardFingerprint;
import dev.vintem.payments.risk.RiskAssessment;
import dev.vintem.payments.risk.RiskContext;
import dev.vintem.payments.risk.RiskEngine;
import dev.vintem.payments.risk.RiskProperties;
import dev.vintem.pix.BrCode;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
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
    private static final int MAX_PAGE = 100;
    private static final int MAX_SUMMARY_DAYS = 31;
    private static final String RISK_DECLINED = "risk_declined";

    private final PaymentRepository payments;
    private final OperationRepository operations;
    private final OperationCompleter completer;
    private final IdempotencyStore idempotency;
    private final PaymentEvents outbox;
    private final SandboxCardProcessor cardProcessor;
    private final PixProperties pix;
    private final RiskEngine riskEngine;
    private final RiskProperties riskProperties;
    private final CardFingerprint cardFingerprint;
    private final PaymentMetrics metrics;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final ObjectMapper json;
    private final SecureRandom random = new SecureRandom();

    public PaymentService(PaymentRepository payments, OperationRepository operations, OperationCompleter completer,
            IdempotencyStore idempotency, PaymentEvents outbox,
            SandboxCardProcessor cardProcessor, PixProperties pix, RiskEngine riskEngine, RiskProperties riskProperties,
            CardFingerprint cardFingerprint, PaymentMetrics metrics, TransactionTemplate tx, Clock clock, ObjectMapper json) {
        this.payments = payments;
        this.operations = operations;
        this.completer = completer;
        this.idempotency = idempotency;
        this.outbox = outbox;
        this.cardProcessor = cardProcessor;
        this.pix = pix;
        this.riskEngine = riskEngine;
        this.riskProperties = riskProperties;
        this.cardFingerprint = cardFingerprint;
        this.metrics = metrics;
        this.tx = tx;
        this.clock = clock;
        this.json = json;
    }

    public PaymentResponse get(Merchant merchant, UUID id) {
        return PaymentResponse.of(owned(merchant, id), clock.instant());
    }

    /** One page of the merchant's payments matching {@code filter}, newest first. */
    public PaymentPage list(Merchant merchant, int limit, UUID startingAfter, PaymentFilter filter) {
        if (limit < 1 || limit > MAX_PAGE) {
            throw PaymentException.validation("limit must be between 1 and " + MAX_PAGE);
        }
        Payment cursor = startingAfter == null ? null : owned(merchant, startingAfter);
        Instant now = clock.instant();
        List<Payment> rows = payments.page(merchant.id(), filter, cursor, limit + 1, now);
        List<PaymentResponse> data = rows.stream().limit(limit).map(p -> PaymentResponse.of(p, now)).toList();
        return new PaymentPage(data, rows.size() > limit);
    }

    /** Receives one page of the export at a time. */
    @FunctionalInterface
    public interface ExportSink {
        void accept(List<PaymentResponse> rows) throws java.io.IOException;
    }

    /**
     * Every payment matching {@code filter}, newest first, handed to {@code sink} in pages of
     * {@code pageSize} read with the list's keyset query, so no transaction or cursor stays open while the
     * client downloads. Statuses are read at one instant for the whole export.
     */
    public void export(Merchant merchant, PaymentFilter filter, int pageSize, ExportSink sink) throws java.io.IOException {
        Instant now = clock.instant();
        Payment cursor = null;
        while (true) {
            List<Payment> rows = payments.page(merchant.id(), filter, cursor, pageSize, now);
            if (!rows.isEmpty()) {
                sink.accept(rows.stream().map(p -> PaymentResponse.of(p, now)).toList());
            }
            if (rows.size() < pageSize) {
                return;
            }
            cursor = rows.getLast();
        }
    }

    /** What moved in {@code [from, to)}; {@code to} defaults to now. The window is at most 31 days. */
    public PaymentSummary summary(Merchant merchant, Instant from, Instant to, String currency) {
        ReportWindow window = ReportWindow.of(from, to, clock.instant(), MAX_SUMMARY_DAYS);
        ReportWindow.checkCurrency(currency);
        long[] counts = payments.counts(merchant.id(), currency, window.from(), window.to());
        long[] money = operations.succeededTotals(merchant.id(), currency, window.from(), window.to());
        return new PaymentSummary(window.from(), window.to(), currency, counts[0], counts[1], counts[2], money[0], money[1], money[2]);
    }

    /** The payment's captures, Pix settlement and refunds, oldest first. */
    public List<OperationView> operations(Merchant merchant, UUID id) {
        return operations.listOf(owned(merchant, id).id());
    }

    public IdempotentResponse createCard(Merchant merchant, String key, CreateCardPaymentRequest request) {
        CardDetails card = request.card();
        if (!Luhn.isValid(card.number())) {
            throw PaymentException.validation("card.number fails the Luhn check");
        }
        checkCurrency(request.currency());
        String fingerprint = cardFingerprint.of(card.number());
        String hash = idempotency.fingerprint("POST /payments/card", request.fingerprintView(fingerprint));
        return stateChange(merchant.id(), key, hash, () -> {
            Instant now = clock.instant();
            Payment payment = authorizeCard(merchant, request, fingerprint, now);
            return idempotency.complete(merchant.id(), key, 201, PaymentResponse.of(payment, now));
        });
    }

    /** Risk check, sandbox authorization, insert and event, in the caller's transaction. */
    private Payment authorizeCard(Merchant merchant, CreateCardPaymentRequest request, String fingerprint, Instant now) {
        CardDetails card = request.card();
        RiskAssessment risk = riskEngine.assess(new RiskContext(merchant.id(), request.amountMinor(), fingerprint, now));
        // A risky card never reaches the processor.
        var authorization = risk.declined(riskProperties.declineScore())
                ? new SandboxCardProcessor.Authorization(false, RISK_DECLINED, card.last4())
                : cardProcessor.authorize(card, YearMonth.from(now.atZone(CARD_EXPIRY_ZONE)));
        var payment = new Payment(UUID.randomUUID(), PaymentMethod.CARD,
                authorization.approved() ? PaymentStatus.AUTHORIZED : PaymentStatus.DECLINED,
                merchant.id(), merchant.ledgerAccountId(), request.amountMinor(), request.currency(), 0, 0,
                request.description(), authorization.last4(), authorization.declineReason(), null, null, null, now, now,
                fingerprint, risk);
        payments.insert(payment);
        metrics.created(payment);
        outbox.append(authorization.approved() ? "payment.authorized" : "payment.declined", PaymentResponse.of(payment, now),
                now, Map.of());
        return payment;
    }

    public IdempotentResponse createPix(Merchant merchant, String key, CreatePixChargeRequest request) {
        checkCurrency(request.currency());
        String hash = idempotency.fingerprint("POST /payments/pix", request);
        return stateChange(merchant.id(), key, hash, () -> {
            Instant now = clock.instant();
            Payment payment = insertPix(merchant, request.amountMinor(), request.description(),
                    now.plusSeconds(request.expirySeconds()), now);
            return idempotency.complete(merchant.id(), key, 201, PaymentResponse.of(payment, now));
        });
    }

    private Payment insertPix(Merchant merchant, long amountMinor, String description, Instant expiresAt, Instant now) {
        String txid = newTxid();
        var payment = new Payment(UUID.randomUUID(), PaymentMethod.PIX, PaymentStatus.PENDING,
                merchant.id(), merchant.ledgerAccountId(), amountMinor, CURRENCY, 0, 0,
                description, null, null, txid, BrCode.payload(pix.key(), pix.merchantName(), pix.city(), amountMinor, txid),
                expiresAt, now, now, null, null);
        payments.insert(payment);
        metrics.created(payment);
        outbox.append("payment.pending", PaymentResponse.of(payment, now), now, Map.of());
        return payment;
    }

    /** The payment link's Pix charge payable at {@code now}, if it has one. */
    public Optional<PaymentResponse> openLinkPix(UUID linkId, Instant now) {
        return payments.openPixOfLink(linkId, now).stream().findFirst().map(p -> PaymentResponse.of(p, now));
    }

    /** Whether a capture or settlement of one of the link's payments is still being posted. */
    public boolean linkPaymentInProgress(UUID linkId) {
        return payments.linkHasPendingOperation(linkId);
    }

    /**
     * The Pix charge a buyer pays a link with, in the caller's transaction, which holds the link's row lock (ADR
     * 0023): the open charge when there is one, else a new one that expires with the link or in 30 minutes.
     * Refuses while a card capture of the link is still being posted.
     */
    public PaymentResponse linkPix(Merchant merchant, UUID linkId, long amountMinor, String description, Instant linkExpiresAt) {
        Instant now = clock.instant();
        var open = openLinkPix(linkId, now);
        if (open.isPresent()) {
            return open.get();
        }
        if (payments.linkHasPendingOperation(linkId)) {
            throw PaymentException.paymentLinkPaymentInProgress(linkId);
        }
        Instant expiresAt = now.plusSeconds(CreatePixChargeRequest.DEFAULT_EXPIRY_SECONDS);
        if (linkExpiresAt != null && linkExpiresAt.isBefore(expiresAt)) {
            expiresAt = linkExpiresAt;
        }
        Payment payment = insertPix(merchant, amountMinor, description, expiresAt, now);
        payments.attachLink(payment.id(), linkId);
        return PaymentResponse.of(payment, now);
    }

    /**
     * A buyer paying a payment link by card (ADR 0023). One transaction claims the key, runs {@code lockLink}
     * (locks the link row and checks it is payable), locks the link's unpaid Pix charges, authorizes the card
     * and, when approved, expires those charges and reserves the full capture. The capture is then posted like
     * any other. Two buyers of one link take turns on the link lock, and the second finds the first's capture
     * pending or the link paid.
     *
     * @return the card payment: DECLINED, CAPTURED, or AUTHORIZED when the ledger could not be reached (the
     *     resumer finishes the capture)
     */
    public PaymentResponse chargeLinkByCard(Merchant merchant, String key, UUID linkId, long amountMinor, String description,
            CardDetails card, Runnable lockLink) {
        if (!Luhn.isValid(card.number())) {
            throw PaymentException.validation("card.number fails the Luhn check");
        }
        var request = new CreateCardPaymentRequest(amountMinor, CURRENCY, description, card);
        String fingerprint = cardFingerprint.of(card.number());
        String hash = idempotency.fingerprint("POST /public/payment-links/" + linkId + "/card", request.fingerprintView(fingerprint));
        // The buyer chooses the key, so it lives in the link's own namespace: it can never claim, or probe for,
        // a key the merchant uses on its API.
        String scopedKey = "link:" + linkId + ":" + key;
        record Start(UUID paymentId, UUID operationId) {}
        Start start = tx.execute(status -> switch (idempotency.claim(merchant.id(), scopedKey, hash)) {
            case Claim.New ignored -> {
                lockLink.run();
                List<Payment> pixCharges = payments.lockPendingPixOfLink(linkId);
                if (payments.linkHasPendingOperation(linkId)) {
                    throw PaymentException.paymentLinkPaymentInProgress(linkId);
                }
                Instant now = clock.instant();
                Payment payment = authorizeCard(merchant, request, fingerprint, now);
                payments.attachLink(payment.id(), linkId);
                if (payment.status() == PaymentStatus.DECLINED) {
                    idempotency.complete(merchant.id(), scopedKey, 201, PaymentResponse.of(payment, now));
                    yield new Start(payment.id(), null);
                }
                // The card pays the link, so no Pix charge of it may be paid any more.
                pixCharges.forEach(charge -> payments.expirePix(charge.id(), now));
                PaymentOperation capture = operations.insertPending(payment.id(), PaymentOperation.Type.CAPTURE, amountMinor, now);
                idempotency.attachOperation(merchant.id(), scopedKey, capture.id());
                yield new Start(payment.id(), capture.id());
            }
            case Claim.Replay replay -> new Start(paymentIdOf(replay.response()), null);
            case Claim.InProgress inProgress -> {
                if (inProgress.operationId() == null) {
                    throw PaymentException.idempotencyInProgress(key);
                }
                yield new Start(operations.findById(inProgress.operationId()).orElseThrow().paymentId(), inProgress.operationId());
            }
        });
        if (start.operationId() != null) {
            try {
                completer.complete(start.operationId());
            } catch (LedgerUnavailableException unavailable) {
                // The capture stays PENDING and the resumer posts it; the link turns PAID then.
            }
        }
        return PaymentResponse.of(payments.findById(start.paymentId()).orElseThrow(), clock.instant());
    }

    private UUID paymentIdOf(IdempotentResponse response) {
        try {
            return UUID.fromString(json.readTree(response.body()).get("id").asText());
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("stored response is not JSON", e);
        }
    }

    public IdempotentResponse voidAuthorization(Merchant merchant, UUID paymentId, String key) {
        String hash = idempotency.fingerprint("POST /payments/" + paymentId + "/void", Map.of());
        return stateChange(merchant.id(), key, hash, () -> {
            Payment payment = lock(merchant, paymentId);
            if (payment.status() != PaymentStatus.AUTHORIZED || !operations.pendingOf(paymentId).isEmpty()) {
                throw PaymentException.invalidState(paymentId, payment.status(), "voided");
            }
            Instant now = clock.instant();
            payments.update(paymentId, PaymentStatus.VOIDED, 0, 0, now);
            PaymentResponse response = PaymentResponse.of(payments.findById(paymentId).orElseThrow(), now);
            outbox.append("payment.voided", response, now, Map.of());
            return idempotency.complete(merchant.id(), key, 200, response);
        });
    }

    public IdempotentResponse capture(Merchant merchant, UUID paymentId, String key, CaptureRequest request) {
        String hash = idempotency.fingerprint("POST /payments/" + paymentId + "/capture", request);
        return moneyMovement(merchant.id(), key, hash, () -> {
            Payment payment = lock(merchant, paymentId);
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

    public IdempotentResponse refund(Merchant merchant, UUID paymentId, String key, RefundRequest request) {
        String hash = idempotency.fingerprint("POST /payments/" + paymentId + "/refunds", request);
        return moneyMovement(merchant.id(), key, hash, () -> {
            Payment payment = lock(merchant, paymentId);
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
            // A charge paid from a Vintém wallet is refunded to that wallet (ADR 0020).
            UUID payer = operations.settlementOf(paymentId).map(PaymentOperation::payerAccountId).orElse(null);
            return operations.insertPending(paymentId, PaymentOperation.Type.REFUND, request.amountMinor(), clock.instant(),
                    payer, null);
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
                if (pending.getFirst().payerReference() != null) {
                    // A Vintém wallet is paying it right now (ADR 0019); the bank must not finish that payment.
                    throw PaymentException.chargePaymentInProgress(payment.id());
                }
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
        return PaymentResponse.of(payments.findById(operation.paymentId()).orElseThrow(), clock.instant());
    }

    /** One transaction: claim the key, do the work, store the response. */
    private IdempotentResponse stateChange(UUID merchantId, String key, String hash, Supplier<IdempotentResponse> work) {
        return tx.execute(status -> switch (idempotency.claim(merchantId, key, hash)) {
            case Claim.New ignored -> work.get();
            case Claim.Replay replay -> replay.response();
            case Claim.InProgress ignored -> throw PaymentException.idempotencyInProgress(key);
        });
    }

    /**
     * Claims the key and reserves the operation in one transaction, then completes the operation.
     * A retry of a key whose operation is still PENDING (ledger was down) resumes that operation.
     */
    private IdempotentResponse moneyMovement(UUID merchantId, String key, String hash, Supplier<PaymentOperation> reserve) {
        record Start(UUID operationId, IdempotentResponse replay, boolean resumed) {}
        Start start = tx.execute(status -> switch (idempotency.claim(merchantId, key, hash)) {
            case Claim.New ignored -> {
                PaymentOperation operation = reserve.get();
                idempotency.attachOperation(merchantId, key, operation.id());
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
        IdempotentResponse stored = idempotency.find(merchantId, key).orElseThrow(() -> PaymentException.idempotencyInProgress(key));
        return new IdempotentResponse(stored.status(), stored.body(), start.resumed());
    }

    /** Another merchant's payment is reported as missing, so ids from other tenants reveal nothing. */
    private Payment owned(Merchant merchant, UUID paymentId) {
        return payments.findById(paymentId)
                .filter(payment -> payment.merchantId().equals(merchant.id()))
                .orElseThrow(() -> PaymentException.paymentNotFound(paymentId.toString()));
    }

    private Payment lock(Merchant merchant, UUID paymentId) {
        return payments.lockById(paymentId)
                .filter(payment -> payment.merchantId().equals(merchant.id()))
                .orElseThrow(() -> PaymentException.paymentNotFound(paymentId.toString()));
    }

    private static void checkCurrency(String currency) {
        if (!CURRENCY.equals(currency)) {
            throw PaymentException.unsupportedCurrency(currency);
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
