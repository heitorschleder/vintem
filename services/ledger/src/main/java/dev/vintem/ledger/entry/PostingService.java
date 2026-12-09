package dev.vintem.ledger.entry;

import dev.vintem.ledger.account.Account;
import dev.vintem.ledger.account.AccountRepository;
import dev.vintem.ledger.error.LedgerException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Writes journal entries. One database transaction per entry: claim the idempotency key, lock the
 * accounts, check currencies and balances, write postings, update balances. Any failure rolls back
 * everything, including the key claim.
 */
@Service
public class PostingService {

    public record PostResult(JournalEntry entry, boolean replayed) {}

    private final AccountRepository accounts;
    private final JournalEntryRepository entries;
    private final boolean backdatedEntries;

    public PostingService(AccountRepository accounts, JournalEntryRepository entries,
            @Value("${vintem.ledger.backdated-entries:false}") boolean backdatedEntries) {
        this.accounts = accounts;
        this.entries = entries;
        this.backdatedEntries = backdatedEntries;
    }

    @Transactional
    public PostResult post(String idempotencyKey, JournalEntryRequest request) {
        EntryValidator.validate(request);
        checkOccurredAt(request.occurredAt());
        String hash = fingerprint(request);
        UUID entryId = UUID.randomUUID();

        if (!entries.claim(entryId, idempotencyKey, hash, request.description(), request.occurredAt())) {
            return replay(idempotencyKey, hash);
        }

        Set<UUID> accountIds = new LinkedHashSet<>();
        request.postings().forEach(posting -> accountIds.add(posting.accountId()));
        Map<UUID, Account> locked = accounts.lockAll(accountIds);
        accountIds.stream()
                .filter(id -> !locked.containsKey(id))
                .findFirst()
                .ifPresent(missing -> {
                    throw LedgerException.unknownAccountInEntry(missing);
                });

        for (PostingRequest posting : request.postings()) {
            Account account = locked.get(posting.accountId());
            if (!account.currency().equals(posting.currency())) {
                throw LedgerException.currencyMismatch(account.id(), account.currency(), posting.currency());
            }
            Account updated = account.withBalance(balanceAfter(account, posting));
            locked.put(updated.id(), updated);
            entries.insertPosting(entryId, posting, updated.balanceMinor());
        }

        // Checked on the final balance, so an entry may move money through an account in any order.
        for (Account account : locked.values()) {
            if (!account.allowNegative() && account.balanceMinor() < 0) {
                throw LedgerException.insufficientBalance(account.id());
            }
            accounts.updateBalance(account.id(), account.balanceMinor());
        }

        return new PostResult(entries.findById(entryId).orElseThrow(), false);
    }

    private void checkOccurredAt(Instant occurredAt) {
        if (occurredAt == null) {
            return;
        }
        if (!backdatedEntries) {
            throw LedgerException.validation("occurredAt is accepted only when backdated entries are on (sandbox only)");
        }
        if (occurredAt.isAfter(Instant.now())) {
            throw LedgerException.validation("occurredAt must not be in the future");
        }
    }

    private PostResult replay(String idempotencyKey, String hash) {
        JournalEntryRepository.KeyRecord existing = entries.findByIdempotencyKey(idempotencyKey).orElseThrow();
        if (!existing.requestHash().equals(hash)) {
            throw LedgerException.idempotencyConflict(idempotencyKey);
        }
        return new PostResult(entries.findById(existing.entryId()).orElseThrow(), true);
    }

    private static long balanceAfter(Account account, PostingRequest posting) {
        try {
            return account.balanceAfter(posting.direction(), posting.amountMinor());
        } catch (ArithmeticException e) {
            throw LedgerException.validation("posting would overflow the balance of account " + account.id());
        }
    }

    /**
     * SHA-256 over a canonical rendering of the request; posting order is significant. Every field
     * is length-prefixed, so no description can imitate a posting.
     */
    static String fingerprint(JournalEntryRequest request) {
        var canonical = new StringBuilder();
        appendField(canonical, request.description());
        for (PostingRequest posting : request.postings()) {
            appendField(canonical, String.valueOf(posting.accountId()));
            appendField(canonical, String.valueOf(posting.direction()));
            appendField(canonical, Long.toString(posting.amountMinor()));
            appendField(canonical, posting.currency());
        }
        // Only a backdated entry adds its date, so fingerprints of ordinary entries stay as they were.
        if (request.occurredAt() != null) {
            appendField(canonical, "occurredAt=" + request.occurredAt());
        }
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(canonical.toString().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required by every Java platform", e);
        }
    }

    private static void appendField(StringBuilder canonical, String value) {
        canonical.append(value.length()).append(':').append(value);
    }
}
