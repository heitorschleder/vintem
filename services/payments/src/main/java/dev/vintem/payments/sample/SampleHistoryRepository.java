package dev.vintem.payments.sample;

import dev.vintem.payments.sample.SampleHistoryPlan.PlannedOperation;
import dev.vintem.payments.sample.SampleHistoryPlan.PlannedPayment;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Rows of the sample history. Inserts ignore rows already written, so a resumed run can repeat them. */
@Repository
public class SampleHistoryRepository {

    private final JdbcClient jdbc;

    public SampleHistoryRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<SampleHistory> find(UUID merchantId) {
        return jdbc.sql("SELECT * FROM sample_history WHERE merchant_id = :merchant")
                .param("merchant", merchantId)
                .query(SampleHistoryRepository::map)
                .optional();
    }

    boolean hasPayments(UUID merchantId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM payment WHERE merchant_id = :merchant)")
                .param("merchant", merchantId)
                .query(Boolean.class)
                .single();
    }

    /** False when another call registered the merchant's history first. */
    boolean claim(UUID merchantId, SampleHistoryPlan plan, Instant now) {
        return jdbc.sql("""
                        INSERT INTO sample_history (merchant_id, seed, first_day, last_day, time_zone, payments, created_at)
                        VALUES (:merchant, :seed, :first, :last, :zone, :payments, :now)
                        ON CONFLICT (merchant_id) DO NOTHING
                        """)
                .param("merchant", merchantId)
                .param("seed", plan.seed())
                .param("first", plan.firstDay())
                .param("last", plan.lastDay())
                .param("zone", plan.zone().getId())
                .param("payments", plan.payments().size())
                .param("now", Timestamp.from(now))
                .update() == 1;
    }

    void complete(UUID merchantId, Instant now) {
        jdbc.sql("UPDATE sample_history SET completed_at = :now WHERE merchant_id = :merchant AND completed_at IS NULL")
                .param("merchant", merchantId)
                .param("now", Timestamp.from(now))
                .update();
    }

    Set<UUID> writtenPayments(UUID merchantId) {
        return new HashSet<>(jdbc.sql("SELECT id FROM payment WHERE merchant_id = :merchant")
                .param("merchant", merchantId)
                .query(UUID.class)
                .list());
    }

    void insertPayment(UUID merchantId, UUID merchantAccountId, PlannedPayment p, String txid, String copyPaste) {
        jdbc.sql("""
                        INSERT INTO payment (id, method, status, merchant_id, merchant_account_id, amount_minor, currency,
                                             captured_minor, refunded_minor, description, card_last4, decline_reason,
                                             pix_txid, pix_copy_paste, pix_expires_at, created_at, updated_at)
                        VALUES (:id, :method, :status, :merchantId, :account, :amount, 'BRL', :captured, :refunded, :description,
                                :last4, :declineReason, :txid, :copyPaste, :expiresAt, :createdAt, :updatedAt)
                        ON CONFLICT (id) DO NOTHING
                        """)
                .param("id", p.id())
                .param("method", p.method().name())
                .param("status", p.status().name())
                .param("merchantId", merchantId)
                .param("account", merchantAccountId)
                .param("amount", p.amountMinor())
                .param("captured", p.capturedMinor())
                .param("refunded", p.refundedMinor())
                .param("description", p.description())
                .param("last4", p.cardLast4())
                .param("declineReason", p.declineReason())
                .param("txid", txid)
                .param("copyPaste", copyPaste)
                .param("expiresAt", p.pixExpiresAt() == null ? null : Timestamp.from(p.pixExpiresAt()))
                .param("createdAt", Timestamp.from(p.createdAt()))
                .param("updatedAt", Timestamp.from(p.updatedAt()))
                .update();
    }

    void insertOperation(UUID paymentId, PlannedOperation op, UUID ledgerEntryId) {
        jdbc.sql("""
                        INSERT INTO payment_operation (id, payment_id, type, amount_minor, status, created_at, completed_at,
                                                       ledger_entry_id)
                        VALUES (:id, :paymentId, :type, :amount, 'SUCCEEDED', :at, :at, :entry)
                        ON CONFLICT (id) DO NOTHING
                        """)
                .param("id", op.id())
                .param("paymentId", paymentId)
                .param("type", op.type().name())
                .param("amount", op.amountMinor())
                .param("at", Timestamp.from(op.at()))
                .param("entry", ledgerEntryId)
                .update();
    }

    private static SampleHistory map(ResultSet rs, int row) throws SQLException {
        LocalDate first = rs.getObject("first_day", LocalDate.class);
        LocalDate last = rs.getObject("last_day", LocalDate.class);
        return new SampleHistory(rs.getLong("seed"), first, last, rs.getString("time_zone"),
                (int) ChronoUnit.DAYS.between(first, last) + 1, rs.getInt("payments"), rs.getTimestamp("completed_at") != null);
    }
}
