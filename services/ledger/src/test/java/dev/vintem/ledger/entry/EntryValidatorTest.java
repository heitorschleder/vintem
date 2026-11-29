package dev.vintem.ledger.entry;

import static dev.vintem.ledger.entry.Direction.CREDIT;
import static dev.vintem.ledger.entry.Direction.DEBIT;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.vintem.ledger.error.LedgerException;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class EntryValidatorTest {

    private static final UUID A = UUID.randomUUID();
    private static final UUID B = UUID.randomUUID();

    private static PostingRequest posting(UUID account, Direction direction, long amount, String currency) {
        return new PostingRequest(account, direction, amount, currency);
    }

    private static JournalEntryRequest entry(PostingRequest... postings) {
        return new JournalEntryRequest("test", List.of(postings));
    }

    private static void assertRejected(JournalEntryRequest request, String slug) {
        assertThatThrownBy(() -> EntryValidator.validate(request))
                .isInstanceOfSatisfying(LedgerException.class, e -> org.assertj.core.api.Assertions
                        .assertThat(e.slug()).isEqualTo(slug));
    }

    @Test
    void rejectsSinglePosting() {
        assertRejected(entry(posting(A, DEBIT, 100, "BRL")), "validation");
    }

    @Test
    void rejectsZeroAndNegativeAmounts() {
        assertRejected(entry(posting(A, DEBIT, 0, "BRL"), posting(B, CREDIT, 0, "BRL")), "validation");
        assertRejected(entry(posting(A, DEBIT, -1, "BRL"), posting(B, CREDIT, -1, "BRL")), "validation");
    }

    @Test
    void rejectsUnbalancedEntry() {
        assertRejected(entry(posting(A, DEBIT, 100, "BRL"), posting(B, CREDIT, 90, "BRL")), "unbalanced-entry");
    }

    @Test
    void rejectsEntryBalancedOnlyAcrossCurrencies() {
        assertRejected(entry(posting(A, DEBIT, 100, "BRL"), posting(B, CREDIT, 100, "USD")), "unbalanced-entry");
    }

    @Test
    void acceptsEntryBalancedPerCurrency() {
        var request = entry(
                posting(A, DEBIT, 100, "BRL"),
                posting(B, CREDIT, 100, "BRL"),
                posting(A, DEBIT, 7, "USD"),
                posting(B, CREDIT, 7, "USD"));
        assertThatCode(() -> EntryValidator.validate(request)).doesNotThrowAnyException();
    }

    @Test
    void rejectsAmountsWhoseSumOverflows() {
        assertRejected(
                entry(
                        posting(A, DEBIT, Long.MAX_VALUE, "BRL"),
                        posting(A, DEBIT, 1, "BRL"),
                        posting(B, CREDIT, Long.MAX_VALUE, "BRL")),
                "validation");
    }
}
