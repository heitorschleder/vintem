package dev.vintem.ledger.entry;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class JournalEntryRepository {

    /** The request fingerprint stored with an idempotency key. */
    record KeyRecord(UUID entryId, String requestHash) {}

    private final JdbcClient jdbc;

    public JournalEntryRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Claims the idempotency key. Returns false when the key is already taken. A concurrent
     * transaction holding the same key makes this call wait until that transaction ends.
     */
    boolean claim(UUID id, String idempotencyKey, String requestHash, String description, Instant occurredAt) {
        return jdbc.sql("""
                        INSERT INTO journal_entry (id, idempotency_key, request_hash, description, created_at)
                        VALUES (:id, :key, :hash, :description, COALESCE(CAST(:occurredAt AS timestamptz), now()))
                        ON CONFLICT (idempotency_key) DO NOTHING
                        """)
                .param("id", id)
                .param("key", idempotencyKey)
                .param("hash", requestHash)
                .param("description", description)
                .param("occurredAt", occurredAt == null ? null : Timestamp.from(occurredAt))
                .update() == 1;
    }

    Optional<KeyRecord> findByIdempotencyKey(String idempotencyKey) {
        return jdbc.sql("SELECT id, request_hash FROM journal_entry WHERE idempotency_key = :key")
                .param("key", idempotencyKey)
                .query((rs, row) -> new KeyRecord(rs.getObject("id", UUID.class), rs.getString("request_hash")))
                .optional();
    }

    void insertPosting(UUID entryId, PostingRequest posting, long balanceAfterMinor) {
        jdbc.sql("""
                        INSERT INTO posting (entry_id, account_id, direction, amount_minor, currency, balance_after_minor)
                        VALUES (:entryId, :accountId, :direction, :amount, :currency, :balanceAfter)
                        """)
                .param("entryId", entryId)
                .param("accountId", posting.accountId())
                .param("direction", posting.direction().name())
                .param("amount", posting.amountMinor())
                .param("currency", posting.currency())
                .param("balanceAfter", balanceAfterMinor)
                .update();
    }

    public Optional<JournalEntry> findById(UUID id) {
        return jdbc.sql("SELECT id, description, created_at FROM journal_entry WHERE id = :id")
                .param("id", id)
                .query((rs, row) -> new JournalEntry(
                        rs.getObject("id", UUID.class),
                        rs.getString("description"),
                        rs.getTimestamp("created_at").toInstant(),
                        postingsOf(id)))
                .optional();
    }

    private List<Posting> postingsOf(UUID entryId) {
        return jdbc.sql("""
                        SELECT seq, account_id, direction, amount_minor, currency, balance_after_minor
                        FROM posting WHERE entry_id = :entryId ORDER BY seq
                        """)
                .param("entryId", entryId)
                .query((rs, row) -> new Posting(
                        rs.getLong("seq"),
                        rs.getObject("account_id", UUID.class),
                        Direction.valueOf(rs.getString("direction")),
                        rs.getLong("amount_minor"),
                        rs.getString("currency"),
                        rs.getLong("balance_after_minor")))
                .list();
    }

    /** Postings of one account with seq below {@code before}, newest first. */
    List<StatementLine> statement(UUID accountId, long before, int limit) {
        return jdbc.sql("""
                        SELECT p.seq, p.entry_id, e.description, p.direction, p.amount_minor, p.currency,
                               p.balance_after_minor, e.created_at
                        FROM posting p JOIN journal_entry e ON e.id = p.entry_id
                        WHERE p.account_id = :accountId AND p.seq < :before
                        ORDER BY p.seq DESC
                        LIMIT :limit
                        """)
                .param("accountId", accountId)
                .param("before", before)
                .param("limit", limit)
                .query((rs, row) -> new StatementLine(
                        rs.getLong("seq"),
                        rs.getObject("entry_id", UUID.class),
                        rs.getString("description"),
                        Direction.valueOf(rs.getString("direction")),
                        rs.getLong("amount_minor"),
                        rs.getString("currency"),
                        rs.getLong("balance_after_minor"),
                        rs.getTimestamp("created_at").toInstant()))
                .list();
    }
}
