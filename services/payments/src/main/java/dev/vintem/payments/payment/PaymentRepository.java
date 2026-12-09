package dev.vintem.payments.payment;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.vintem.payments.risk.RiskAssessment;
import dev.vintem.payments.risk.RiskSignal;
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

    private static final TypeReference<List<RiskSignal>> SIGNALS = new TypeReference<>() {};

    private final JdbcClient jdbc;
    private final ObjectMapper json;

    public PaymentRepository(JdbcClient jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    void insert(Payment p) {
        jdbc.sql("""
                        INSERT INTO payment (id, method, status, merchant_id, merchant_account_id, amount_minor, currency,
                                             captured_minor, refunded_minor, description, card_last4, decline_reason,
                                             pix_txid, pix_copy_paste, pix_expires_at, created_at, updated_at,
                                             card_fingerprint, risk_score, risk_signals)
                        VALUES (:id, :method, :status, :merchantId, :merchant, :amount, :currency, :captured, :refunded, :description,
                                :last4, :declineReason, :txid, :copyPaste, :expiresAt, :createdAt, :updatedAt,
                                :fingerprint, :riskScore, CAST(:riskSignals AS jsonb))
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
                .param("fingerprint", p.cardFingerprint())
                .param("riskScore", p.risk() == null ? null : p.risk().score())
                .param("riskSignals", p.risk() == null ? null : write(p.risk().signals()))
                .update();
    }

    public Optional<Payment> findById(UUID id) {
        return jdbc.sql("SELECT * FROM payment WHERE id = :id").param("id", id).query(this::map).optional();
    }

    /**
     * The merchant's payments matching {@code filter}, newest first, after the {@code startingAfter} payment
     * when given. PENDING and EXPIRED compare the stored Pix expiry with {@code now}, as the API shows them.
     */
    List<Payment> page(UUID merchantId, PaymentFilter filter, Payment startingAfter, int limit, Instant now) {
        StringBuilder where = new StringBuilder("merchant_id = :merchant");
        var params = new java.util.HashMap<String, Object>();
        params.put("merchant", merchantId);
        params.put("limit", limit);
        if (startingAfter != null) {
            where.append(" AND (created_at, id) < (:cursorCreatedAt, :cursorId)");
            params.put("cursorCreatedAt", timestamp(startingAfter.createdAt()));
            params.put("cursorId", startingAfter.id());
        }
        if (filter.from() != null) {
            where.append(" AND created_at >= :from");
            params.put("from", timestamp(filter.from()));
        }
        if (filter.to() != null) {
            where.append(" AND created_at < :to");
            params.put("to", timestamp(filter.to()));
        }
        if (filter.method() != null) {
            where.append(" AND method = :method");
            params.put("method", filter.method().name());
        }
        if (filter.status() == PaymentStatus.EXPIRED) {
            where.append(" AND status = 'PENDING' AND pix_expires_at <= :now");
            params.put("now", timestamp(now));
        } else if (filter.status() == PaymentStatus.PENDING) {
            where.append(" AND status = 'PENDING' AND (pix_expires_at IS NULL OR pix_expires_at > :now)");
            params.put("now", timestamp(now));
        } else if (filter.status() != null) {
            where.append(" AND status = :status");
            params.put("status", filter.status().name());
        }
        return jdbc.sql("SELECT * FROM payment WHERE " + where + " ORDER BY created_at DESC, id DESC LIMIT :limit")
                .params(params)
                .query(this::map)
                .list();
    }

    /** Counts of the merchant's payments created in {@code [from, to)}: all, approved cards, declined cards. */
    long[] counts(UUID merchantId, String currency, Instant from, Instant to) {
        return jdbc.sql("""
                        SELECT count(*) AS total,
                               count(*) FILTER (WHERE method = 'CARD' AND status <> 'DECLINED') AS approved,
                               count(*) FILTER (WHERE method = 'CARD' AND status = 'DECLINED') AS declined
                        FROM payment
                        WHERE merchant_id = :merchant AND currency = :currency AND created_at >= :from AND created_at < :to
                        """)
                .param("merchant", merchantId)
                .param("currency", currency)
                .param("from", timestamp(from))
                .param("to", timestamp(to))
                .query((rs, row) -> new long[] {rs.getLong("total"), rs.getLong("approved"), rs.getLong("declined")})
                .single();
    }

    /** Locks the payment row until the transaction ends; every state change goes through this. */
    Optional<Payment> lockById(UUID id) {
        return jdbc.sql("SELECT * FROM payment WHERE id = :id FOR UPDATE").param("id", id).query(this::map).optional();
    }

    Optional<Payment> findByTxid(String txid) {
        return jdbc.sql("SELECT * FROM payment WHERE pix_txid = :txid").param("txid", txid).query(this::map).optional();
    }

    Optional<Payment> lockByTxid(String txid) {
        return jdbc.sql("SELECT * FROM payment WHERE pix_txid = :txid FOR UPDATE")
                .param("txid", txid)
                .query(this::map)
                .optional();
    }

    void attachLink(UUID paymentId, UUID linkId) {
        jdbc.sql("UPDATE payment SET payment_link_id = :link WHERE id = :id").param("id", paymentId).param("link", linkId).update();
    }

    /** The link's Pix charges still payable at {@code now} (at most one), read without locking. */
    List<Payment> openPixOfLink(UUID linkId, Instant now) {
        return jdbc.sql("""
                        SELECT * FROM payment WHERE payment_link_id = :link AND method = 'PIX' AND status = 'PENDING'
                                              AND pix_expires_at > :now
                        ORDER BY created_at DESC
                        """)
                .param("link", linkId)
                .param("now", timestamp(now))
                .query(this::map)
                .list();
    }

    /** Locks every unpaid Pix charge of the link, expired or not, so no wallet or bank can start settling one. */
    List<Payment> lockPendingPixOfLink(UUID linkId) {
        return jdbc.sql("""
                        SELECT * FROM payment WHERE payment_link_id = :link AND method = 'PIX' AND status = 'PENDING'
                        ORDER BY id FOR UPDATE
                        """)
                .param("link", linkId)
                .query(this::map)
                .list();
    }

    /** Ends a Pix charge's validity now; its derived status becomes EXPIRED. */
    void expirePix(UUID id, Instant now) {
        jdbc.sql("UPDATE payment SET pix_expires_at = :now, updated_at = :now WHERE id = :id AND pix_expires_at > :now")
                .param("id", id)
                .param("now", timestamp(now))
                .update();
    }

    /** Whether a capture or settlement of any of the link's payments is still being posted (ledger slow or down). */
    boolean linkHasPendingOperation(UUID linkId) {
        return jdbc.sql("""
                        SELECT EXISTS (SELECT 1 FROM payment_operation o JOIN payment p ON p.id = o.payment_id
                                       WHERE p.payment_link_id = :link AND o.status = 'PENDING')
                        """)
                .param("link", linkId)
                .query(Boolean.class)
                .single();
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

    private String write(List<RiskSignal> signals) {
        try {
            return json.writeValueAsString(signals);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("risk signals could not be serialized", e);
        }
    }

    private RiskAssessment risk(ResultSet rs) throws SQLException {
        String signals = rs.getString("risk_signals");
        if (signals == null) {
            return null;
        }
        try {
            return new RiskAssessment(rs.getInt("risk_score"), json.readValue(signals, SIGNALS));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("stored risk signals are not valid JSON", e);
        }
    }

    private Payment map(ResultSet rs, int row) throws SQLException {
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
                instant(rs, "updated_at"),
                rs.getString("card_fingerprint"),
                risk(rs));
    }
}
