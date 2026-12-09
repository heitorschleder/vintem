package dev.vintem.payments.payment;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * A merchant's payments between {@code from} (inclusive) and {@code to} (exclusive), per day of
 * {@code timeZone}, in one currency. As in {@link PaymentSummary}, counts go by creation time and money
 * by the time the capture, Pix settlement or refund succeeded.
 */
public record PaymentReport(
        Instant from,
        Instant to,
        String timeZone,
        String currency,
        List<Day> days,
        List<MethodTotal> methods,
        Cards cards,
        Refunds refunds) {

    /** One local date; every date of the window is listed, with zeros when nothing happened. */
    public record Day(LocalDate date, long paymentCount, long volumeMinor, long refundedMinor) {}

    /** Payments created with the method, and the money it brought in (captures or Pix settlements). */
    public record MethodTotal(PaymentMethod method, long paymentCount, long volumeMinor) {}

    /** Card payments created in the window; declined ones by reason, most frequent first. */
    public record Cards(long approved, long declined, List<DeclineReason> declineReasons) {}

    public record DeclineReason(String reason, long count) {}

    public record Refunds(long count, long amountMinor) {}
}
