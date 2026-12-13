package dev.vintem.payments.sample;

import dev.vintem.payments.error.PaymentException;
import dev.vintem.payments.ledger.LedgerClient;
import dev.vintem.payments.ledger.LedgerProperties;
import dev.vintem.payments.merchant.Merchant;
import dev.vintem.payments.payment.LedgerEntries;
import dev.vintem.payments.payment.Payment;
import dev.vintem.payments.payment.PaymentMethod;
import dev.vintem.payments.payment.PaymentOperation;
import dev.vintem.payments.pix.PixProperties;
import dev.vintem.payments.sample.SampleHistoryPlan.PlannedOperation;
import dev.vintem.payments.sample.SampleHistoryPlan.PlannedPayment;
import dev.vintem.pix.BrCode;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Writes a merchant's sample history (ADR 0024): for each planned payment, oldest first, posts its operations to the
 * ledger dated when they happened, in date order across payments, and stores each payment with its operations in one
 * transaction once they are posted. Only a merchant
 * without payments gets one, so its ledger statement stays in date order. No events or webhooks are sent: this is
 * the past. An interrupted run resumes from the stored seed; the ledger replays the entries it already has.
 */
@Service
@ConditionalOnProperty("vintem.payments.sample-history.enabled")
public class SampleHistoryService {

    public record Result(SampleHistory history, boolean created) {}

    /** Seeds stay below 2^53, so JavaScript reads them exactly. */
    static final long MAX_SEED = 1L << 53;

    private final SampleHistoryRepository repository;
    private final LedgerClient ledger;
    private final LedgerProperties accounts;
    private final PixProperties pix;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final ZoneId zone;
    private final SecureRandom random = new SecureRandom();

    public SampleHistoryService(SampleHistoryRepository repository, LedgerClient ledger, LedgerProperties accounts,
            PixProperties pix, TransactionTemplate tx, Clock clock, SampleHistoryProperties properties) {
        this.repository = repository;
        this.ledger = ledger;
        this.accounts = accounts;
        this.pix = pix;
        this.tx = tx;
        this.clock = clock;
        this.zone = properties.timeZone();
    }

    /**
     * Returns the merchant's history, writing it first when there is none (or the last run stopped half-way).
     * {@code seed} and {@code days} (1 to 90) apply to a new history only; null picks them from a random seed.
     */
    public Result create(Merchant merchant, Long seed, Integer days) {
        var existing = repository.find(merchant.id());
        if (existing.isPresent() && existing.get().complete()) {
            return new Result(existing.get(), false);
        }
        SampleHistoryPlan plan;
        if (existing.isPresent()) {
            SampleHistory h = existing.get();
            plan = SampleHistoryPlan.generate(merchant.id(), h.seed(), h.firstDay(), h.lastDay(), ZoneId.of(h.timeZone()));
        } else {
            if (days != null && (days < 1 || days > 90)) {
                throw PaymentException.validation("days must be between 1 and 90");
            }
            if (seed != null && (seed < 1 || seed >= MAX_SEED)) {
                throw PaymentException.validation("seed must be between 1 and 2^53 - 1");
            }
            if (repository.hasPayments(merchant.id())) {
                throw PaymentException.sampleHistoryUnavailable();
            }
            long chosen = seed != null ? seed : random.nextLong(1, MAX_SEED);
            LocalDate lastDay = LocalDate.ofInstant(clock.instant(), zone).minusDays(1);
            int span = days != null ? days : SampleHistoryPlan.daysFor(chosen);
            plan = SampleHistoryPlan.generate(merchant.id(), chosen, lastDay.minusDays(span - 1L), lastDay, zone);
            if (!repository.claim(merchant.id(), plan, clock.instant())) {
                // Someone else started it a moment ago: help write the history they registered (same rows, same
                // keys), but the history is theirs, not created by this call.
                return new Result(create(merchant, null, null).history(), false);
            }
        }
        write(merchant, plan);
        repository.complete(merchant.id(), clock.instant());
        return new Result(repository.find(merchant.id()).orElseThrow(), true);
    }

    /**
     * Posts every operation in the order it happened, across payments, so the ledger's sequence (which orders
     * statements) matches the dates. A payment is stored once its last operation is posted.
     */
    private void write(Merchant merchant, SampleHistoryPlan plan) {
        var written = repository.writtenPayments(merchant.id());
        var planIds = plan.payments().stream().map(PlannedPayment::id).collect(java.util.stream.Collectors.toSet());
        if (!planIds.containsAll(written)) {
            // A live payment arrived while the history was unfinished (or between the check and the claim): older
            // entries written after it would put the merchant's statement out of date order.
            throw PaymentException.sampleHistoryUnavailable();
        }
        var pending = plan.payments().stream().filter(p -> !written.contains(p.id())).toList();
        Map<UUID, Payment> payments = new HashMap<>();
        Map<UUID, List<UUID>> entries = new HashMap<>();
        // A payment that moves no money (declined, voided, expired Pix) is a step at its creation time, so a ledger
        // outage leaves only the days before it written, not a whole window of declines.
        record Step(PlannedPayment payment, PlannedOperation operation, java.time.Instant at) {}
        var steps = new ArrayList<Step>();
        for (PlannedPayment planned : pending) {
            payments.put(planned.id(), payment(merchant, planned));
            entries.put(planned.id(), new ArrayList<>());
            if (planned.operations().isEmpty()) {
                steps.add(new Step(planned, null, planned.createdAt()));
            }
            planned.operations().forEach(op -> steps.add(new Step(planned, op, op.at())));
        }
        steps.sort(Comparator.comparing(Step::at));
        for (Step step : steps) {
            PlannedPayment planned = step.payment();
            PlannedOperation op = step.operation();
            Payment payment = payments.get(planned.id());
            if (op == null) {
                store(merchant, planned, payment, List.of());
                continue;
            }
            var operation = new PaymentOperation(op.id(), planned.id(), op.type(), op.amountMinor(),
                    PaymentOperation.Status.SUCCEEDED, null, null, null);
            List<UUID> posted = entries.get(planned.id());
            posted.add(ledger.post(operation.ledgerKey(), LedgerEntries.describe(operation, payment, id -> merchant.name()),
                    LedgerEntries.postings(operation, payment, accounts), op.at()));
            if (posted.size() == planned.operations().size()) {
                store(merchant, planned, payment, posted);
            }
        }
    }

    private Payment payment(Merchant merchant, PlannedPayment planned) {
        String txid = planned.method() == PaymentMethod.PIX ? txid(planned.id()) : null;
        String copyPaste = txid == null ? null : BrCode.payload(pix.key(), pix.merchantName(), pix.city(), planned.amountMinor(), txid);
        return new Payment(planned.id(), planned.method(), planned.status(), merchant.id(), merchant.ledgerAccountId(),
                planned.amountMinor(), "BRL", planned.capturedMinor(), planned.refundedMinor(), planned.description(),
                planned.cardLast4(), planned.declineReason(), txid, copyPaste, planned.pixExpiresAt(), planned.createdAt(),
                planned.updatedAt(), null, null);
    }

    private void store(Merchant merchant, PlannedPayment planned, Payment payment, List<UUID> entries) {
        tx.executeWithoutResult(status -> {
            repository.insertPayment(merchant.id(), merchant.ledgerAccountId(), planned, payment.pixTxid(), payment.pixCopyPaste());
            for (int i = 0; i < planned.operations().size(); i++) {
                repository.insertOperation(planned.id(), planned.operations().get(i), entries.get(i));
            }
        });
    }

    /** 25 characters, the Pix limit, derived from the payment id so a resumed run gives the same one. */
    private static String txid(UUID paymentId) {
        return "SAMPLE" + paymentId.toString().replace("-", "").substring(0, 19);
    }
}
