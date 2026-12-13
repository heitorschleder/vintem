package dev.vintem.payments.payment;

import dev.vintem.payments.ledger.LedgerClient.LedgerPosting;
import dev.vintem.payments.ledger.LedgerProperties;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;

/**
 * The journal entry an operation posts: its description and postings. Shared by {@link OperationCompleter}
 * and the sample history (ADR 0024), so a generated payment lands in the ledger exactly like a real one.
 */
public final class LedgerEntries {

    private LedgerEntries() {}

    public static List<LedgerPosting> postings(PaymentOperation operation, Payment payment, LedgerProperties accounts) {
        UUID clearing;
        if (operation.payerAccountId() != null) {
            // Paid from a Vintém wallet: the money leaves the payer's wallet, not the Pix rail (ADR 0019),
            // and a refund of it goes back there (ADR 0020).
            clearing = operation.payerAccountId();
        } else {
            clearing = payment.method() == PaymentMethod.CARD ? accounts.cardClearingAccount() : accounts.pixClearingAccount();
        }
        UUID merchant = payment.merchantAccountId();
        long amount = operation.amountMinor();
        String currency = payment.currency();
        boolean moneyIn = operation.type() != PaymentOperation.Type.REFUND;
        return List.of(
                new LedgerPosting(moneyIn ? clearing : merchant, "DEBIT", amount, currency),
                new LedgerPosting(moneyIn ? merchant : clearing, "CREDIT", amount, currency));
    }

    /** {@code merchantName} is read only for a refund to a wallet, whose statement shows the merchant. */
    public static String describe(PaymentOperation operation, Payment payment, Function<UUID, String> merchantName) {
        if (operation.type() == PaymentOperation.Type.REFUND && operation.payerAccountId() != null) {
            // The holder's statement shows this description as the line's title (ADR 0020).
            return "Refund from " + merchantName.apply(payment.merchantId());
        }
        String what = switch (operation.type()) {
            case CAPTURE -> "Card capture";
            case PIX_SETTLEMENT -> operation.payerAccountId() == null ? "Pix received" : "Pix payment from a Vintém wallet";
            case REFUND -> payment.method() == PaymentMethod.CARD ? "Card refund" : "Pix refund";
        };
        return what + " for payment " + payment.id();
    }
}
