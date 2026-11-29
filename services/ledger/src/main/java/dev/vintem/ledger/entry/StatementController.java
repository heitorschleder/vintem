package dev.vintem.ledger.entry;

import dev.vintem.ledger.account.AccountService;
import dev.vintem.ledger.error.LedgerException;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Account statement: postings newest first, paged with a keyset cursor on the posting sequence. */
@RestController
public class StatementController {

    public record Statement(List<StatementLine> items, Long nextBefore) {}

    private static final int MAX_LIMIT = 100;

    private final AccountService accounts;
    private final JournalEntryRepository entries;

    public StatementController(AccountService accounts, JournalEntryRepository entries) {
        this.accounts = accounts;
        this.entries = entries;
    }

    @GetMapping("/accounts/{id}/postings")
    public Statement statement(
            @PathVariable UUID id,
            @RequestParam(required = false) Long before,
            @RequestParam(defaultValue = "50") int limit) {
        if (limit < 1 || limit > MAX_LIMIT) {
            throw LedgerException.validation("limit must be between 1 and " + MAX_LIMIT);
        }
        accounts.get(id);
        List<StatementLine> page = entries.statement(id, before == null ? Long.MAX_VALUE : before, limit + 1);
        if (page.size() <= limit) {
            return new Statement(page, null);
        }
        List<StatementLine> items = page.subList(0, limit);
        return new Statement(items, items.getLast().seq());
    }
}
