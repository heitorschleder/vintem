package dev.vintem.payments.payment;

import dev.vintem.payments.error.PaymentException;
import java.time.Duration;
import java.time.Instant;

/** A checked {@code [from, to)} window for the read-only totals endpoints; {@code to} defaults to now. */
record ReportWindow(Instant from, Instant to) {

    static ReportWindow of(Instant from, Instant to, Instant now, int maxDays) {
        if (from == null) {
            throw PaymentException.validation("from is required");
        }
        Instant end = to == null ? now : to;
        if (!from.isBefore(end)) {
            throw PaymentException.validation("from must be before to");
        }
        if (Duration.between(from, end).compareTo(Duration.ofDays(maxDays)) > 0) {
            throw PaymentException.validation("the window must be at most " + maxDays + " days");
        }
        return new ReportWindow(from, end);
    }

    static void checkCurrency(String currency) {
        if (!currency.matches("[A-Z]{3}")) {
            throw PaymentException.validation("currency must be an ISO 4217 code");
        }
    }
}
