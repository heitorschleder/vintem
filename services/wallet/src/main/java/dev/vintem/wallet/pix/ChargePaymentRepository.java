package dev.vintem.wallet.pix;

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

/** Every statement commits on its own; the row's status and lease carry the state between them, as for transfers. */
@Repository
public class ChargePaymentRepository {

    private static final String SELECT = """
            SELECT c.*, h.ledger_account_id AS payer_account
            FROM pix_charge_payment c JOIN holder h ON h.id = c.holder_id
            """;

    private final JdbcClient jdbc;

    public ChargePaymentRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Reserves a PENDING payment under the holder's key; false when a PENDING or COMPLETED one holds it. */
    public boolean insertPending(UUID id, UUID holderId, String idempotencyKey, String requestHash, String txid,
            UUID paymentId, String merchantName, long amountMinor, Instant now) {
        return jdbc.sql("""
                        INSERT INTO pix_charge_payment (id, holder_id, idempotency_key, request_hash, txid, payment_id,
                                                        merchant_name, amount_minor, status, created_at)
                        VALUES (:id, :holder, :key, :hash, :txid, :payment, :merchant, :amount, 'PENDING', :now)
                        ON CONFLICT (holder_id, idempotency_key) WHERE status <> 'FAILED' DO NOTHING
                        """)
                .param("id", id)
                .param("holder", holderId)
                .param("key", idempotencyKey)
                .param("hash", requestHash)
                .param("txid", txid)
                .param("payment", paymentId)
                .param("merchant", merchantName)
                .param("amount", amountMinor)
                .param("now", Timestamp.from(now))
                .update() == 1;
    }

    public Optional<ChargePayment> findByKey(UUID holderId, String idempotencyKey) {
        return jdbc.sql(SELECT + " WHERE c.holder_id = :holder AND c.idempotency_key = :key AND c.status <> 'FAILED'")
                .param("holder", holderId)
                .param("key", idempotencyKey)
                .query(ChargePaymentRepository::map)
                .optional();
    }

    public Optional<ChargePayment> findById(UUID id) {
        return jdbc.sql(SELECT + " WHERE c.id = :id").param("id", id).query(ChargePaymentRepository::map).optional();
    }

    /** Completed payments by the ledger entries that moved their money (for statement lines). */
    public List<ChargePayment> completedByEntries(List<UUID> entryIds) {
        if (entryIds.isEmpty()) {
            return List.of();
        }
        return jdbc.sql(SELECT + " WHERE c.status = 'COMPLETED' AND c.ledger_entry_id IN (:entries)")
                .param("entries", entryIds)
                .query(ChargePaymentRepository::map)
                .list();
    }

    /** The right to call payments for a PENDING payment until {@code now + lease}; false if taken or finished. */
    public boolean acquireLease(UUID id, Instant now, Duration lease) {
        return jdbc.sql("""
                        UPDATE pix_charge_payment SET lease_until = :until
                        WHERE id = :id AND status = 'PENDING' AND (lease_until IS NULL OR lease_until < :now)
                        """)
                .param("id", id)
                .param("now", Timestamp.from(now))
                .param("until", Timestamp.from(now.plus(lease)))
                .update() == 1;
    }

    public void releaseLease(UUID id) {
        jdbc.sql("UPDATE pix_charge_payment SET lease_until = NULL WHERE id = :id").param("id", id).update();
    }

    public void complete(UUID id, UUID ledgerEntryId, Instant now) {
        int updated = jdbc.sql("""
                        UPDATE pix_charge_payment SET status = 'COMPLETED', ledger_entry_id = :entry, completed_at = :now,
                                                      lease_until = NULL
                        WHERE id = :id AND status = 'PENDING'
                        """)
                .param("id", id)
                .param("entry", ledgerEntryId)
                .param("now", Timestamp.from(now))
                .update();
        if (updated != 1) {
            // Only the lease holder finishes a payment, so this means the lease logic is broken.
            throw new IllegalStateException("charge payment " + id + " was not PENDING after payments paid it");
        }
    }

    /** Marks the payment FAILED, which releases its idempotency key. */
    public void fail(UUID id, String reason) {
        jdbc.sql("""
                        UPDATE pix_charge_payment SET status = 'FAILED', failure_reason = :reason, lease_until = NULL
                        WHERE id = :id AND status = 'PENDING'
                        """)
                .param("id", id)
                .param("reason", reason)
                .update();
    }

    public List<UUID> pendingCreatedBefore(Instant cutoff, int limit) {
        return jdbc.sql("""
                        SELECT id FROM pix_charge_payment WHERE status = 'PENDING' AND created_at < :cutoff
                        ORDER BY created_at LIMIT :limit
                        """)
                .param("cutoff", Timestamp.from(cutoff))
                .param("limit", limit)
                .query(UUID.class)
                .list();
    }

    private static ChargePayment map(ResultSet rs, int row) throws SQLException {
        Timestamp completed = rs.getTimestamp("completed_at");
        return new ChargePayment(
                rs.getObject("id", UUID.class),
                rs.getObject("holder_id", UUID.class),
                rs.getObject("payer_account", UUID.class),
                rs.getString("request_hash"),
                rs.getString("txid"),
                rs.getObject("payment_id", UUID.class),
                rs.getString("merchant_name"),
                rs.getLong("amount_minor"),
                ChargePayment.Status.valueOf(rs.getString("status")),
                rs.getString("failure_reason"),
                rs.getObject("ledger_entry_id", UUID.class),
                rs.getTimestamp("created_at").toInstant(),
                completed == null ? null : completed.toInstant());
    }
}
