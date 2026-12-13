package dev.vintem.payments.payment;

import dev.vintem.payments.error.PaymentException;
import dev.vintem.payments.merchant.Merchant;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Builds {@link PaymentReport}: two grouped queries, folded and zero-filled here. */
@Service
public class ReportService {

    static final int MAX_DAYS = 92;
    private static final Logger log = LoggerFactory.getLogger(ReportService.class);
    private static final String NO_REASON = "unknown";

    private final ReportRepository reports;
    private final Clock clock;

    public ReportService(ReportRepository reports, Clock clock) {
        this.reports = reports;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public PaymentReport report(Merchant merchant, Instant from, Instant to, String timeZone, String currency) {
        // A day of slack in elapsed time: 92 local days can be 92 days and an hour across a DST change.
        ReportWindow window = ReportWindow.of(from, to, clock.instant(), MAX_DAYS + 1);
        ReportWindow.checkCurrency(currency);
        ZoneId zone = zone(timeZone);
        LocalDate first = window.from().atZone(zone).toLocalDate();
        LocalDate last = window.to().minusNanos(1).atZone(zone).toLocalDate();
        if (ChronoUnit.DAYS.between(first, last) + 1 > MAX_DAYS) {
            throw PaymentException.validation("the window must be at most " + MAX_DAYS + " days");
        }

        Map<LocalDate, long[]> days = new TreeMap<>(); // count, volume, refunded
        for (LocalDate day = first; !day.isAfter(last); day = day.plusDays(1)) {
            days.put(day, new long[3]);
        }
        Map<PaymentMethod, long[]> methods = new EnumMap<>(PaymentMethod.class); // count, volume
        for (PaymentMethod method : PaymentMethod.values()) {
            methods.put(method, new long[2]);
        }
        long approved = 0;
        long declined = 0;
        Map<String, Long> reasons = new LinkedHashMap<>();
        long refundCount = 0;
        long refundedMinor = 0;

        for (var bucket : reports.payments(merchant.id(), currency, window.from(), window.to(), zone)) {
            dayOf(days, bucket.day())[0] += bucket.count();
            methods.get(bucket.method())[0] += bucket.count();
            if (bucket.method() == PaymentMethod.CARD) {
                if (bucket.declined()) {
                    declined += bucket.count();
                    reasons.merge(bucket.declineReason() == null ? NO_REASON : bucket.declineReason(), bucket.count(), Long::sum);
                } else {
                    approved += bucket.count();
                }
            }
        }
        for (var bucket : reports.operations(merchant.id(), currency, window.from(), window.to(), zone)) {
            long[] day = dayOf(days, bucket.day());
            if (bucket.type() == PaymentOperation.Type.REFUND) {
                day[2] += bucket.amountMinor();
                refundCount += bucket.count();
                refundedMinor += bucket.amountMinor();
            } else {
                day[1] += bucket.amountMinor();
                methods.get(bucket.method())[1] += bucket.amountMinor();
            }
        }

        List<PaymentReport.Day> dayList = new ArrayList<>();
        days.forEach((date, v) -> dayList.add(new PaymentReport.Day(date, v[0], v[1], v[2])));
        List<PaymentReport.MethodTotal> methodList = List.of(PaymentMethod.PIX, PaymentMethod.CARD).stream()
                .map(m -> new PaymentReport.MethodTotal(m, methods.get(m)[0], methods.get(m)[1]))
                .toList();
        List<PaymentReport.DeclineReason> reasonList = reasons.entrySet().stream()
                .map(e -> new PaymentReport.DeclineReason(e.getKey(), e.getValue()))
                .sorted(Comparator.comparingLong(PaymentReport.DeclineReason::count).reversed()
                        .thenComparing(PaymentReport.DeclineReason::reason))
                .toList();
        return new PaymentReport(window.from(), window.to(), zone.getId(), currency, dayList, methodList,
                new PaymentReport.Cards(approved, declined, reasonList), new PaymentReport.Refunds(refundCount, refundedMinor));
    }

    /**
     * The day Postgres grouped a row into. Java listed the window's days and Postgres assigned rows to them;
     * if their time zone rules ever disagree, the row still counts (on its own day) instead of failing.
     */
    private static long[] dayOf(Map<LocalDate, long[]> days, LocalDate day) {
        return days.computeIfAbsent(day, d -> {
            log.warn("report row on {} is outside the window's days; the JVM and Postgres time zone data may differ", d);
            return new long[3];
        });
    }

    /**
     * Region ids only ("America/Sao_Paulo", "UTC"). Postgres reads a bare offset such as "+03:00" with the
     * POSIX sign, the opposite of Java, and reads names like "CET" as fixed abbreviations where Java has
     * summer time; either would put rows on the wrong day.
     */
    /** A region time zone (America/Sao_Paulo) or UTC; offsets and abbreviations are refused. */
    static ZoneId zone(String timeZone) {
        boolean region = timeZone.equals("UTC") || (timeZone.contains("/") && !timeZone.startsWith("Etc/"));
        if (!region || !ZoneId.getAvailableZoneIds().contains(timeZone)) {
            throw PaymentException.validation("timeZone must be an IANA time zone, such as America/Sao_Paulo");
        }
        return ZoneId.of(timeZone);
    }
}
