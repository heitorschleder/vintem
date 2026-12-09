package dev.vintem.payments.payment;

import java.math.BigDecimal;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** RFC 4180 rows of the payments export. Amounts are decimals with a dot; instants are ISO-8601 UTC. */
final class PaymentCsv {

    static final String BOM = "\uFEFF";

    static final String HEADER =
            "id,created_at,method,status,amount,captured,refunded,currency,description,card_last4,decline_reason,pix_txid";

    private PaymentCsv() {}

    static String row(PaymentResponse p) {
        return Stream.of(
                        p.id().toString(),
                        p.createdAt().toString(),
                        p.method().name(),
                        p.status().name(),
                        amount(p.amountMinor()),
                        amount(p.capturedMinor()),
                        amount(p.refundedMinor()),
                        p.currency(),
                        p.description(),
                        p.card() == null ? null : p.card().last4(),
                        p.declineReason(),
                        p.pix() == null ? null : p.pix().txid())
                .map(PaymentCsv::field)
                .collect(Collectors.joining(","));
    }

    static String rows(List<PaymentResponse> payments) {
        StringBuilder out = new StringBuilder();
        payments.forEach(p -> out.append(row(p)).append("\r\n"));
        return out.toString();
    }

    /**
     * One cell. Merchant text that starts like a formula (=, +, -, @, tab, carriage return) gets a leading
     * apostrophe so a spreadsheet shows it as text instead of running it.
     */
    static String field(String value) {
        if (value == null) {
            return "";
        }
        String text = !value.isEmpty() && "=+-@\t\r".indexOf(value.charAt(0)) >= 0 ? "'" + value : value;
        if (text.contains(",") || text.contains("\"") || text.contains("\n") || text.contains("\r")) {
            return "\"" + text.replace("\"", "\"\"") + "\"";
        }
        return text;
    }

    /** Minor units as a two-decimal amount (BRL has two). */
    static String amount(long minor) {
        return BigDecimal.valueOf(minor, 2).toPlainString();
    }
}
