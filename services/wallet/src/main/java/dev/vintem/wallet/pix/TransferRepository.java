package dev.vintem.wallet.pix;

import dev.vintem.wallet.holder.Holder;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Every statement commits on its own; the transfer row's status and lease carry the state between them. */
@Repository
public class TransferRepository {

    private static final String SELECT = """
            SELECT t.id, t.holder_id, s.name AS sender_name, s.ledger_account_id AS sender_account, t.request_hash, t.recipient_key,
                   t.amount_minor, t.description, t.status, t.ledger_entry_id, t.failure_reason, t.created_at,
                   t.completed_at, r.id AS r_id, r.name AS r_name, r.document AS r_document,
                   r.ledger_account_id AS r_account
            FROM pix_transfer t
            JOIN holder s ON s.id = t.holder_id
            JOIN holder r ON r.id = t.recipient_holder_id
            """;

    private final JdbcClient jdbc;

    public TransferRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Reserves a PENDING transfer under the sender's idempotency key. Returns false when the key is
     * already held by a PENDING or COMPLETED transfer (a concurrent insert of the same key waits for
     * the other transaction to end first).
     */
    public boolean insertPending(UUID id, UUID holderId, String idempotencyKey, String requestHash, UUID recipientId,
            String recipientKey, long amountMinor, String description, Instant now) {
        return jdbc.sql("""
                        INSERT INTO pix_transfer (id, holder_id, idempotency_key, request_hash, recipient_holder_id,
                                                  recipient_key, amount_minor, description, status, created_at)
                        VALUES (:id, :holder, :key, :hash, :recipient, :recipientKey, :amount, :description, 'PENDING', :now)
                        ON CONFLICT (holder_id, idempotency_key) WHERE status <> 'FAILED' DO NOTHING
                        """)
                .param("id", id)
                .param("holder", holderId)
                .param("key", idempotencyKey)
                .param("hash", requestHash)
                .param("recipient", recipientId)
                .param("recipientKey", recipientKey)
                .param("amount", amountMinor)
                .param("description", description)
                .param("now", Timestamp.from(now))
                .update() == 1;
    }

    /** The PENDING or COMPLETED transfer holding the sender's idempotency key. */
    public Optional<PixTransfer> findByKey(UUID holderId, String idempotencyKey) {
        return jdbc.sql(SELECT + " WHERE t.holder_id = :holder AND t.idempotency_key = :key AND t.status <> 'FAILED'")
                .param("holder", holderId)
                .param("key", idempotencyKey)
                .query(TransferRepository::transfer)
                .optional();
    }

    public Optional<PixTransfer> findById(UUID id) {
        return jdbc.sql(SELECT + " WHERE t.id = :id").param("id", id).query(TransferRepository::transfer).optional();
    }

    /** The holder's transfers in one status, newest first. */
    public List<PixTransfer> byHolderAndStatus(UUID holderId, PixTransfer.Status status, int limit) {
        return jdbc.sql(SELECT + " WHERE t.holder_id = :holder AND t.status = :status ORDER BY t.created_at DESC, t.id DESC LIMIT :limit")
                .param("holder", holderId)
                .param("status", status.name())
                .param("limit", limit)
                .query(TransferRepository::transfer)
                .list();
    }

    /** Completed transfers by the ledger entries that moved their money (for statement lines). */
    public List<PixTransfer> completedByEntries(List<UUID> entryIds) {
        if (entryIds.isEmpty()) {
            return List.of();
        }
        return jdbc.sql(SELECT + " WHERE t.status = 'COMPLETED' AND t.ledger_entry_id IN (:entries)")
                .param("entries", entryIds)
                .query(TransferRepository::transfer)
                .list();
    }

    /**
     * Grants the right to post a PENDING transfer until {@code now + lease}. Returns false when the
     * transfer is no longer PENDING or another caller holds an unexpired lease.
     */
    public boolean acquireLease(UUID id, Instant now, Duration lease) {
        return jdbc.sql("""
                        UPDATE pix_transfer SET lease_until = :until
                        WHERE id = :id AND status = 'PENDING' AND (lease_until IS NULL OR lease_until < :now)
                        """)
                .param("id", id)
                .param("now", Timestamp.from(now))
                .param("until", Timestamp.from(now.plus(lease)))
                .update() == 1;
    }

    public void releaseLease(UUID id) {
        jdbc.sql("UPDATE pix_transfer SET lease_until = NULL WHERE id = :id").param("id", id).update();
    }

    public void complete(UUID id, UUID ledgerEntryId, Instant now) {
        int updated = jdbc.sql("""
                        UPDATE pix_transfer SET status = 'COMPLETED', ledger_entry_id = :entry, completed_at = :now,
                                                lease_until = NULL
                        WHERE id = :id AND status = 'PENDING'
                        """)
                .param("id", id)
                .param("entry", ledgerEntryId)
                .param("now", Timestamp.from(now))
                .update();
        if (updated != 1) {
            // Only the lease holder finishes a transfer, so this means the lease logic is broken.
            throw new IllegalStateException("transfer " + id + " was not PENDING after its ledger post");
        }
    }

    /** Marks the transfer FAILED, which releases its idempotency key. */
    public void fail(UUID id, String reason) {
        jdbc.sql("UPDATE pix_transfer SET status = 'FAILED', failure_reason = :reason, lease_until = NULL WHERE id = :id AND status = 'PENDING'")
                .param("id", id)
                .param("reason", reason)
                .update();
    }

    public List<UUID> pendingCreatedBefore(Instant cutoff, int limit) {
        return jdbc.sql("SELECT id FROM pix_transfer WHERE status = 'PENDING' AND created_at < :cutoff ORDER BY created_at LIMIT :limit")
                .param("cutoff", Timestamp.from(cutoff))
                .param("limit", limit)
                .query(UUID.class)
                .list();
    }

    private static PixTransfer transfer(ResultSet rs, int row) throws SQLException {
        Holder recipient = new Holder(rs.getObject("r_id", UUID.class), rs.getString("r_name"),
                rs.getString("r_document").trim(), rs.getObject("r_account", UUID.class));
        Timestamp completed = rs.getTimestamp("completed_at");
        return new PixTransfer(
                rs.getObject("id", UUID.class),
                rs.getObject("holder_id", UUID.class),
                rs.getString("sender_name"),
                rs.getObject("sender_account", UUID.class),
                rs.getString("request_hash"),
                recipient,
                rs.getString("recipient_key"),
                rs.getLong("amount_minor"),
                rs.getString("description"),
                PixTransfer.Status.valueOf(rs.getString("status")),
                rs.getObject("ledger_entry_id", UUID.class),
                rs.getString("failure_reason"),
                rs.getTimestamp("created_at").toInstant(),
                completed == null ? null : completed.toInstant());
    }
}
