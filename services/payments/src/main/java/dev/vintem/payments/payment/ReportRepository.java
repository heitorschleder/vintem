package dev.vintem.payments.payment;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The grouped rows behind {@link PaymentReport}. Days are dates in the given zone. */
@Repository
class ReportRepository {

    /** Payments created on a day, by method, outcome and decline reason. */
    record PaymentBucket(LocalDate day, PaymentMethod method, boolean declined, String declineReason, long count) {}

    /** Succeeded operations completed on a day, by payment method and operation type. */
    record OperationBucket(LocalDate day, PaymentMethod method, PaymentOperation.Type type, long amountMinor, long count) {}

    private final JdbcClient jdbc;

    ReportRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Reads the merchant's rows through the payment_merchant_recent index (merchant_id, created_at). */
    List<PaymentBucket> payments(UUID merchantId, String currency, Instant from, Instant to, ZoneId zone) {
        return jdbc.sql("""
                        SELECT (created_at AT TIME ZONE :zone)::date AS day, method, status = 'DECLINED' AS declined,
                               decline_reason, count(*) AS n
                        FROM payment
                        WHERE merchant_id = :merchant AND currency = :currency AND created_at >= :from AND created_at < :to
                        GROUP BY 1, 2, 3, 4
                        """)
                .param("zone", zone.getId())
                .param("merchant", merchantId)
                .param("currency", currency)
                .param("from", Timestamp.from(from))
                .param("to", Timestamp.from(to))
                .query((rs, row) -> new PaymentBucket(
                        rs.getObject("day", LocalDate.class),
                        PaymentMethod.valueOf(rs.getString("method")),
                        rs.getBoolean("declined"),
                        rs.getString("decline_reason"),
                        rs.getLong("n")))
                .list();
    }

    /** Reads the window through payment_operation_succeeded_completed (completed_at, succeeded only). */
    List<OperationBucket> operations(UUID merchantId, String currency, Instant from, Instant to, ZoneId zone) {
        return jdbc.sql("""
                        SELECT (o.completed_at AT TIME ZONE :zone)::date AS day, p.method, o.type,
                               sum(o.amount_minor) AS amount, count(*) AS n
                        FROM payment_operation o JOIN payment p ON p.id = o.payment_id
                        WHERE p.merchant_id = :merchant AND p.currency = :currency AND o.status = 'SUCCEEDED'
                          AND o.completed_at >= :from AND o.completed_at < :to
                        GROUP BY 1, 2, 3
                        """)
                .param("zone", zone.getId())
                .param("merchant", merchantId)
                .param("currency", currency)
                .param("from", Timestamp.from(from))
                .param("to", Timestamp.from(to))
                .query((rs, row) -> new OperationBucket(
                        rs.getObject("day", LocalDate.class),
                        PaymentMethod.valueOf(rs.getString("method")),
                        PaymentOperation.Type.valueOf(rs.getString("type")),
                        rs.getLong("amount"),
                        rs.getLong("n")))
                .list();
    }
}
