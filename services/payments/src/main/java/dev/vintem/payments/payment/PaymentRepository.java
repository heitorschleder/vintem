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
public class PaymentRepository {

    private final JdbcClient jdbc;

    public PaymentRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    void insert(Payment p) {
        jdbc.sql("""
                        INSERT INTO payment (id, method, status, merchant_id, merchant_account_id, amount_minor, currency,
                                             captured_minor, refunded_minor, description, card_last4, decline_reason,
                                             pix_txid, pix_copy_paste, pix_expires_at, created_at, updated_at)
                        VALUES (:id, :method, :status, :merchantId, :merchant, :amount, :currency, :captured, :refunded, :description,
                                :last4, :declineReason, :txid, :copyPaste, :expiresAt, :createdAt, :updatedAt)
                        """)
                .param("id", p.id())
                .param("method", p.method().name())
                .param("status", p.status().name())
                .param("merchantId", p.merchantId())
                .param("merchant", p.merchantAccountId())
                .param("amount", p.amountMinor())
                .param("currency", p.currency())
                .param("captured", p.capturedMinor())
                .param("refunded", p.refundedMinor())
                .param("description", p.description())
                .param("last4", p.cardLast4())
                .param("declineReason", p.declineReason())
                .param("txid", p.pixTxid())
                .param("copyPaste", p.pixCopyPaste())
                .param("expiresAt", timestamp(p.pixExpiresAt()))
                .param("createdAt", timestamp(p.createdAt()))
                .param("updatedAt", timestamp(p.updatedAt()))
                .update();
    }

    public Optional<Payment> findById(UUID id) {
        return jdbc.sql("SELECT * FROM payment WHERE id = :id").param("id", id).query(PaymentRepository::map).optional();
    }

    /** The merchant's payments, newest first, after the {@code startingAfter} payment when given. */
    List<Payment> page(UUID merchantId, Payment startingAfter, int limit) {
        if (startingAfter == null) {
            return jdbc.sql("SELECT * FROM payment WHERE merchant_id = :merchant ORDER BY created_at DESC, id DESC LIMIT :limit")
                    .param("merchant", merchantId)
                    .param("limit", limit)
                    .query(PaymentRepository::map)
                    .list();
        }
        return jdbc.sql("""
                        SELECT * FROM payment WHERE merchant_id = :merchant AND (created_at, id) < (:createdAt, :id)
                        ORDER BY created_at DESC, id DESC LIMIT :limit
                        """)
                .param("merchant", merchantId)
                .param("createdAt", timestamp(startingAfter.createdAt()))
                .param("id", startingAfter.id())
                .param("limit", limit)
                .query(PaymentRepository::map)
                .list();
    }

    /** Locks the payment row until the transaction ends; every state change goes through this. */
    Optional<Payment> lockById(UUID id) {
        return jdbc.sql("SELECT * FROM payment WHERE id = :id FOR UPDATE").param("id", id).query(PaymentRepository::map).optional();
    }

    Optional<Payment> lockByTxid(String txid) {
        return jdbc.sql("SELECT * FROM payment WHERE pix_txid = :txid FOR UPDATE")
                .param("txid", txid)
                .query(PaymentRepository::map)
                .optional();
    }

    void update(UUID id, PaymentStatus status, long capturedMinor, long refundedMinor, Instant now) {
        jdbc.sql("""
                        UPDATE payment SET status = :status, captured_minor = :captured, refunded_minor = :refunded,
                                           updated_at = :now
                        WHERE id = :id
                        """)
                .param("id", id)
                .param("status", status.name())
                .param("captured", capturedMinor)
                .param("refunded", refundedMinor)
                .param("now", timestamp(now))
                .update();
    }

    private static Timestamp timestamp(Instant instant) {
        return instant == null ? null : Timestamp.from(instant);
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp value = rs.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }

    private static Payment map(ResultSet rs, int row) throws SQLException {
        return new Payment(
                rs.getObject("id", UUID.class),
                PaymentMethod.valueOf(rs.getString("method")),
                PaymentStatus.valueOf(rs.getString("status")),
                rs.getObject("merchant_id", UUID.class),
                rs.getObject("merchant_account_id", UUID.class),
                rs.getLong("amount_minor"),
                rs.getString("currency"),
                rs.getLong("captured_minor"),
                rs.getLong("refunded_minor"),
                rs.getString("description"),
                rs.getString("card_last4"),
                rs.getString("decline_reason"),
                rs.getString("pix_txid"),
                rs.getString("pix_copy_paste"),
                instant(rs, "pix_expires_at"),
                instant(rs, "created_at"),
                instant(rs, "updated_at"));
    }
}
