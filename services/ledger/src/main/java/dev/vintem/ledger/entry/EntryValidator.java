package dev.vintem.ledger.entry;

import dev.vintem.ledger.error.LedgerException;
import java.util.Map;
import java.util.TreeMap;

/** Checks that do not need the database: shape, positive amounts, and debits == credits per currency. */
final class EntryValidator {

    private EntryValidator() {}

    static void validate(JournalEntryRequest request) {
        if (request.postings().size() < 2) {
            throw LedgerException.validation("a journal entry needs at least two postings");
        }
        Map<String, Long> netByCurrency = new TreeMap<>();
        for (PostingRequest posting : request.postings()) {
            if (posting.amountMinor() <= 0) {
                throw LedgerException.validation("amountMinor must be greater than zero");
            }
            long signed = posting.direction() == Direction.DEBIT ? posting.amountMinor() : -posting.amountMinor();
            try {
                netByCurrency.merge(posting.currency(), signed, Math::addExact);
            } catch (ArithmeticException e) {
                throw LedgerException.validation("posting amounts overflow a 64-bit total");
            }
        }
        netByCurrency.forEach((currency, net) -> {
            if (net != 0) {
                throw LedgerException.unbalancedEntry(currency, net);
            }
        });
    }
}
