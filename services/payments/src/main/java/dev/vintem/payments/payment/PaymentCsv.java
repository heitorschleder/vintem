package dev.vintem.payments.payment;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Rows of the payments export in the format Brazilian spreadsheets open as columns: {@code ;} between fields,
 * amounts with a decimal comma, {@code created_at} as {@code dd/mm/aaaa hh:mm:ss} local time. Otherwise RFC 4180.
 */
final class PaymentCsv {

    static final String BOM = "\uFEFF";
    static final char SEPARATOR = ';';

    static final String HEADER =
            "id;created_at;method;status;amount;captured;refunded;currency;description;card_last4;decline_reason;pix_txid";

    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss");

    private PaymentCsv() {}

    static String row(PaymentResponse p, ZoneId zone) {
        return Stream.of(
                        p.id().toString(),
                        dateTime(p.createdAt(), zone),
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
                .collect(Collectors.joining(String.valueOf(SEPARATOR)));
    }

    static String rows(List<PaymentResponse> payments, ZoneId zone) {
        StringBuilder out = new StringBuilder();
        payments.forEach(p -> out.append(row(p, zone)).append("\r\n"));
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
        if (text.indexOf(SEPARATOR) >= 0 || text.contains("\"") || text.contains("\n") || text.contains("\r")) {
            return "\"" + text.replace("\"", "\"\"") + "\"";
        }
        return text;
    }

    /** Minor units as a two-decimal amount with a decimal comma (BRL has two) and no thousands separator. */
    static String amount(long minor) {
        return BigDecimal.valueOf(minor, 2).toPlainString().replace('.', ',');
    }

    static String dateTime(Instant instant, ZoneId zone) {
        return DATE_TIME.format(instant.atZone(zone));
    }
}
