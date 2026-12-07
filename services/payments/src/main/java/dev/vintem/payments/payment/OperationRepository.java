package dev.vintem.payments.payment;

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

@Repository
public class OperationRepository {

    private final JdbcClient jdbc;

    public OperationRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    PaymentOperation insertPending(UUID paymentId, PaymentOperation.Type type, long amountMinor, Instant now) {
        return insertPending(paymentId, type, amountMinor, now, null, null);
    }

    /**
     * A PENDING operation; a wallet-paid Pix settlement carries its payer and reference (ADR 0019), a
     * refund of one carries the payer only (ADR 0020).
     */
    PaymentOperation insertPending(UUID paymentId, PaymentOperation.Type type, long amountMinor, Instant now,
            UUID payerAccountId, String payerReference) {
        var operation = new PaymentOperation(UUID.randomUUID(), paymentId, type, amountMinor, PaymentOperation.Status.PENDING,
                payerAccountId, payerReference, null);
        jdbc.sql("""
                        INSERT INTO payment_operation (id, payment_id, type, amount_minor, status, created_at,
                                                       payer_account_id, payer_reference)
                        VALUES (:id, :paymentId, :type, :amount, 'PENDING', :now, :payer, :reference)
                        """)
                .param("id", operation.id())
                .param("paymentId", paymentId)
                .param("type", type.name())
                .param("amount", amountMinor)
                .param("now", Timestamp.from(now))
                .param("payer", payerAccountId)
                .param("reference", payerReference)
                .update();
        return operation;
    }

    /** The Pix settlement that paid the payment, if it is paid. */
    Optional<PaymentOperation> settlementOf(UUID paymentId) {
        return jdbc.sql("""
                        SELECT * FROM payment_operation
                        WHERE payment_id = :paymentId AND type = 'PIX_SETTLEMENT' AND status = 'SUCCEEDED'
                        """)
                .param("paymentId", paymentId)
                .query(OperationRepository::map)
                .optional();
    }

    Optional<PaymentOperation> findById(UUID id) {
        return jdbc.sql("SELECT * FROM payment_operation WHERE id = :id").param("id", id).query(OperationRepository::map).optional();
    }

    Optional<PaymentOperation> lockById(UUID id) {
        return jdbc.sql("SELECT * FROM payment_operation WHERE id = :id FOR UPDATE")
                .param("id", id)
                .query(OperationRepository::map)
                .optional();
    }

    /** Operations of a payment that are still PENDING. Call with the payment row locked. */
    List<PaymentOperation> pendingOf(UUID paymentId) {
        return jdbc.sql("SELECT * FROM payment_operation WHERE payment_id = :paymentId AND status = 'PENDING' ORDER BY created_at")
                .param("paymentId", paymentId)
                .query(OperationRepository::map)
                .list();
    }

    List<UUID> pendingCreatedBefore(Instant cutoff, int limit) {
        return jdbc.sql("""
                        SELECT id FROM payment_operation WHERE status = 'PENDING' AND created_at < :cutoff
                        ORDER BY created_at LIMIT :limit
                        """)
                .param("cutoff", Timestamp.from(cutoff))
                .param("limit", limit)
                .query(UUID.class)
                .list();
    }

    /**
     * Takes the right to post a PENDING operation until {@code now + lease}. Returns false when the
     * operation is no longer PENDING or another completer holds an unexpired lease.
     */
    boolean acquireLease(UUID id, Instant now, Duration lease) {
        return jdbc.sql("""
                        UPDATE payment_operation SET in_flight_until = :until
                        WHERE id = :id AND status = 'PENDING' AND (in_flight_until IS NULL OR in_flight_until < :now)
                        """)
                .param("id", id)
                .param("now", Timestamp.from(now))
                .param("until", Timestamp.from(now.plus(lease)))
                .update() == 1;
    }

    void releaseLease(UUID id) {
        jdbc.sql("UPDATE payment_operation SET in_flight_until = NULL WHERE id = :id").param("id", id).update();
    }

    void finish(UUID id, PaymentOperation.Status status, String failureReason, Instant now) {
        finish(id, status, failureReason, null, now);
    }

    void finish(UUID id, PaymentOperation.Status status, String failureReason, UUID ledgerEntryId, Instant now) {
        jdbc.sql("""
                        UPDATE payment_operation
                        SET status = :status, failure_reason = :reason, ledger_entry_id = :entry, completed_at = :now
                        WHERE id = :id
                        """)
                .param("id", id)
                .param("status", status.name())
                .param("reason", failureReason)
                .param("entry", ledgerEntryId)
                .param("now", Timestamp.from(now))
                .update();
    }

    /** Sums of the merchant's operations that succeeded in {@code [from, to)}: money in, money refunded, refund count. */
    long[] succeededTotals(UUID merchantId, String currency, Instant from, Instant to) {
        return jdbc.sql("""
                        SELECT coalesce(sum(o.amount_minor) FILTER (WHERE o.type IN ('CAPTURE', 'PIX_SETTLEMENT')), 0) AS volume,
                               coalesce(sum(o.amount_minor) FILTER (WHERE o.type = 'REFUND'), 0) AS refunded,
                               count(*) FILTER (WHERE o.type = 'REFUND') AS refunds
                        FROM payment_operation o JOIN payment p ON p.id = o.payment_id
                        WHERE p.merchant_id = :merchant AND p.currency = :currency AND o.status = 'SUCCEEDED'
                          AND o.completed_at >= :from AND o.completed_at < :to
                        """)
                .param("merchant", merchantId)
                .param("currency", currency)
                .param("from", Timestamp.from(from))
                .param("to", Timestamp.from(to))
                .query((rs, row) -> new long[] {rs.getLong("volume"), rs.getLong("refunded"), rs.getLong("refunds")})
                .single();
    }

    /** Every operation of a payment, oldest first. */
    List<OperationView> listOf(UUID paymentId) {
        return jdbc.sql("SELECT * FROM payment_operation WHERE payment_id = :paymentId ORDER BY created_at, id")
                .param("paymentId", paymentId)
                .query((rs, row) -> new OperationView(
                        rs.getObject("id", UUID.class),
                        PaymentOperation.Type.valueOf(rs.getString("type")),
                        rs.getLong("amount_minor"),
                        PaymentOperation.Status.valueOf(rs.getString("status")),
                        rs.getString("failure_reason"),
                        instant(rs.getTimestamp("created_at")),
                        instant(rs.getTimestamp("completed_at"))))
                .list();
    }

    private static Instant instant(Timestamp value) {
        return value == null ? null : value.toInstant();
    }

    private static PaymentOperation map(ResultSet rs, int row) throws SQLException {
        return new PaymentOperation(
                rs.getObject("id", UUID.class),
                rs.getObject("payment_id", UUID.class),
                PaymentOperation.Type.valueOf(rs.getString("type")),
                rs.getLong("amount_minor"),
                PaymentOperation.Status.valueOf(rs.getString("status")),
                rs.getObject("payer_account_id", UUID.class),
                rs.getString("payer_reference"),
                rs.getObject("ledger_entry_id", UUID.class));
    }
}
