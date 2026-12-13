package dev.vintem.payments.link;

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
public class PaymentLinkRepository {

    private final JdbcClient jdbc;

    public PaymentLinkRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    void insert(PaymentLink link) {
        jdbc.sql("""
                        INSERT INTO payment_link (id, merchant_id, amount_minor, currency, description, expires_at, status,
                                                  payment_id, paid_at, created_at)
                        VALUES (:id, :merchant, :amount, :currency, :description, :expiresAt, :status, NULL, NULL, :createdAt)
                        """)
                .param("id", link.id())
                .param("merchant", link.merchantId())
                .param("amount", link.amountMinor())
                .param("currency", link.currency())
                .param("description", link.description())
                .param("expiresAt", timestamp(link.expiresAt()))
                .param("status", link.status().name())
                .param("createdAt", timestamp(link.createdAt()))
                .update();
    }

    public Optional<PaymentLink> findById(UUID id) {
        return jdbc.sql("SELECT * FROM payment_link WHERE id = :id").param("id", id).query(PaymentLinkRepository::map).optional();
    }

    /** Locks the link row until the transaction ends; every payment of a link starts with this. */
    Optional<PaymentLink> lockById(UUID id) {
        return jdbc.sql("SELECT * FROM payment_link WHERE id = :id FOR UPDATE")
                .param("id", id)
                .query(PaymentLinkRepository::map)
                .optional();
    }

    /** The merchant's links, newest first, after the {@code startingAfter} link when given. */
    List<PaymentLink> page(UUID merchantId, PaymentLink startingAfter, int limit) {
        if (startingAfter == null) {
            return jdbc.sql("SELECT * FROM payment_link WHERE merchant_id = :merchant ORDER BY created_at DESC, id DESC LIMIT :limit")
                    .param("merchant", merchantId)
                    .param("limit", limit)
                    .query(PaymentLinkRepository::map)
                    .list();
        }
        return jdbc.sql("""
                        SELECT * FROM payment_link WHERE merchant_id = :merchant AND (created_at, id) < (:createdAt, :id)
                        ORDER BY created_at DESC, id DESC LIMIT :limit
                        """)
                .param("merchant", merchantId)
                .param("createdAt", timestamp(startingAfter.createdAt()))
                .param("id", startingAfter.id())
                .param("limit", limit)
                .query(PaymentLinkRepository::map)
                .list();
    }

    /**
     * Marks the link of {@code paymentId} PAID by that payment, if the payment belongs to a link that is still
     * OPEN. Empty when the payment has no link or the link is already paid.
     */
    Optional<PaymentLink> markPaid(UUID paymentId, Instant now) {
        return jdbc.sql("""
                        UPDATE payment_link SET status = 'PAID', payment_id = :payment, paid_at = :now
                        WHERE id = (SELECT payment_link_id FROM payment WHERE id = :payment) AND status = 'OPEN'
                        RETURNING *
                        """)
                .param("payment", paymentId)
                .param("now", timestamp(now))
                .query(PaymentLinkRepository::map)
                .optional();
    }

    /** Whether {@code paymentId} was made for a link. */
    boolean isLinkPayment(UUID paymentId) {
        return jdbc.sql("SELECT payment_link_id IS NOT NULL FROM payment WHERE id = :payment")
                .param("payment", paymentId)
                .query(Boolean.class)
                .optional()
                .orElse(false);
    }

    private static Timestamp timestamp(Instant instant) {
        return instant == null ? null : Timestamp.from(instant);
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp value = rs.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }

    private static PaymentLink map(ResultSet rs, int row) throws SQLException {
        return new PaymentLink(
                rs.getObject("id", UUID.class),
                rs.getObject("merchant_id", UUID.class),
                rs.getLong("amount_minor"),
                rs.getString("currency"),
                rs.getString("description"),
                instant(rs, "expires_at"),
                PaymentLinkStatus.valueOf(rs.getString("status")),
                rs.getObject("payment_id", UUID.class),
                instant(rs, "paid_at"),
                instant(rs, "created_at"));
    }
}
