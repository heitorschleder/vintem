package dev.vintem.payments.payment;

import dev.vintem.payments.error.PaymentException;
import dev.vintem.payments.merchant.Merchant;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Builds {@link PaymentReport}: two grouped queries, folded and zero-filled here. */
@Service
public class ReportService {

    static final int MAX_DAYS = 92;
    private static final String NO_REASON = "unknown";

    private final ReportRepository reports;
    private final Clock clock;

    public ReportService(ReportRepository reports, Clock clock) {
        this.reports = reports;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public PaymentReport report(Merchant merchant, Instant from, Instant to, String timeZone, String currency) {
        ReportWindow window = ReportWindow.of(from, to, clock.instant(), MAX_DAYS);
        ReportWindow.checkCurrency(currency);
        ZoneId zone = zone(timeZone);

        Map<LocalDate, long[]> days = new TreeMap<>(); // count, volume, refunded
        LocalDate last = window.to().minusNanos(1).atZone(zone).toLocalDate();
        for (LocalDate day = window.from().atZone(zone).toLocalDate(); !day.isAfter(last); day = day.plusDays(1)) {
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
            days.get(bucket.day())[0] += bucket.count();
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
            long[] day = days.get(bucket.day());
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

    /** Region ids only: Postgres reads a bare offset such as "+03:00" with the POSIX sign, the opposite of Java. */
    private static ZoneId zone(String timeZone) {
        if (!ZoneId.getAvailableZoneIds().contains(timeZone)) {
            throw PaymentException.validation("timeZone must be an IANA time zone, such as America/Sao_Paulo");
        }
        return ZoneId.of(timeZone);
    }
}
