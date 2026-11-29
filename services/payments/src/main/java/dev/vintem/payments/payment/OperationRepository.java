package dev.vintem.payments.payment;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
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
        var operation = new PaymentOperation(UUID.randomUUID(), paymentId, type, amountMinor, PaymentOperation.Status.PENDING);
        jdbc.sql("""
                        INSERT INTO payment_operation (id, payment_id, type, amount_minor, status, created_at)
                        VALUES (:id, :paymentId, :type, :amount, 'PENDING', :now)
                        """)
                .param("id", operation.id())
                .param("paymentId", paymentId)
                .param("type", type.name())
                .param("amount", amountMinor)
                .param("now", Timestamp.from(now))
                .update();
        return operation;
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

    void finish(UUID id, PaymentOperation.Status status, String failureReason, Instant now) {
        jdbc.sql("UPDATE payment_operation SET status = :status, failure_reason = :reason, completed_at = :now WHERE id = :id")
                .param("id", id)
                .param("status", status.name())
                .param("reason", failureReason)
                .param("now", Timestamp.from(now))
                .update();
    }

    private static PaymentOperation map(ResultSet rs, int row) throws SQLException {
        return new PaymentOperation(
                rs.getObject("id", UUID.class),
                rs.getObject("payment_id", UUID.class),
                PaymentOperation.Type.valueOf(rs.getString("type")),
                rs.getLong("amount_minor"),
                PaymentOperation.Status.valueOf(rs.getString("status")));
    }
}
