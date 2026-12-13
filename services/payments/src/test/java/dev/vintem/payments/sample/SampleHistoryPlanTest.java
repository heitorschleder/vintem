package dev.vintem.payments.sample;

import static org.assertj.core.api.Assertions.assertThat;

import dev.vintem.payments.payment.PaymentMethod;
import dev.vintem.payments.payment.PaymentOperation;
import dev.vintem.payments.payment.PaymentStatus;
import dev.vintem.payments.sample.SampleHistoryPlan.PlannedOperation;
import dev.vintem.payments.sample.SampleHistoryPlan.PlannedPayment;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class SampleHistoryPlanTest {

    static final ZoneId ZONE = ZoneId.of("America/Sao_Paulo");
    static final LocalDate LAST = LocalDate.of(2026, 12, 8);
    static final LocalDate FIRST = LAST.minusDays(89);
    static final java.util.UUID MERCHANT = java.util.UUID.fromString("00000000-0000-4000-a000-0000000000aa");

    @Test
    void sameSeedOnAnotherMerchantGivesTheSamePaymentsUnderOtherIds() {
        var other = java.util.UUID.fromString("00000000-0000-4000-a000-0000000000bb");
        var mine = SampleHistoryPlan.generate(MERCHANT, 42, FIRST, LAST, ZONE).payments();
        var theirs = SampleHistoryPlan.generate(other, 42, FIRST, LAST, ZONE).payments();

        assertThat(theirs).hasSameSizeAs(mine);
        assertThat(theirs.get(0).amountMinor()).isEqualTo(mine.get(0).amountMinor());
        var mineIds = mine.stream().flatMap(p -> java.util.stream.Stream.concat(java.util.stream.Stream.of(p.id()),
                p.operations().stream().map(PlannedOperation::id))).collect(Collectors.toSet());
        assertThat(theirs).allSatisfy(p -> {
            assertThat(mineIds).doesNotContain(p.id());
            p.operations().forEach(op -> assertThat(mineIds).doesNotContain(op.id()));
        });
    }

    @Test
    void sameSeedSamePlan() {
        assertThat(SampleHistoryPlan.generate(MERCHANT, 42, FIRST, LAST, ZONE))
                .isEqualTo(SampleHistoryPlan.generate(MERCHANT, 42, FIRST, LAST, ZONE));
    }

    @Test
    void differentSeedsDiffer() {
        var a = SampleHistoryPlan.generate(MERCHANT, 1, FIRST, LAST, ZONE).payments();
        var b = SampleHistoryPlan.generate(MERCHANT, 2, FIRST, LAST, ZONE).payments();
        assertThat(a).isNotEqualTo(b);
        assertThat(a.getFirst().id()).isNotEqualTo(b.getFirst().id());
    }

    @Test
    void daysBetween30And90() {
        for (long seed = 0; seed < 500; seed++) {
            assertThat(SampleHistoryPlan.daysFor(seed)).isBetween(30, 90);
        }
    }

    @Test
    void everythingInsideTheWindowAndOrdered() {
        var plan = SampleHistoryPlan.generate(MERCHANT, 7, FIRST, LAST, ZONE);
        Instant start = FIRST.atStartOfDay(ZONE).toInstant();
        Instant end = LAST.plusDays(1).atStartOfDay(ZONE).toInstant();

        assertThat(plan.payments()).isSortedAccordingTo(Comparator.comparing(PlannedPayment::createdAt));
        for (PlannedPayment p : plan.payments()) {
            assertThat(p.createdAt()).isBetween(start, end.minusNanos(1));
            assertThat(p.amountMinor()).isPositive();
            Instant previous = p.createdAt();
            for (PlannedOperation op : p.operations()) {
                assertThat(op.at()).isAfterOrEqualTo(previous).isBefore(end);
                previous = op.at();
            }
        }
    }

    @Test
    void amountsAndStatusesAddUp() {
        for (PlannedPayment p : SampleHistoryPlan.generate(MERCHANT, 11, FIRST, LAST, ZONE).payments()) {
            long in = p.operations().stream().filter(op -> op.type() != PaymentOperation.Type.REFUND)
                    .mapToLong(PlannedOperation::amountMinor).sum();
            long out = p.operations().stream().filter(op -> op.type() == PaymentOperation.Type.REFUND)
                    .mapToLong(PlannedOperation::amountMinor).sum();
            assertThat(p.capturedMinor()).isEqualTo(in);
            assertThat(p.refundedMinor()).isEqualTo(out).isLessThanOrEqualTo(in);
            switch (p.status()) {
                case CAPTURED, PAID -> assertThat(out).isZero();
                case REFUNDED -> assertThat(out).isEqualTo(in);
                case PARTIALLY_REFUNDED -> assertThat(out).isPositive().isLessThan(in);
                case DECLINED, VOIDED -> assertThat(p.operations()).isEmpty();
                case PENDING -> assertThat(p.pixExpiresAt()).isNotNull().isBefore(LAST.plusDays(1).atStartOfDay(ZONE).toInstant());
                default -> throw new AssertionError("unexpected status " + p.status());
            }
            assertThat(p.description()).endsWith("(sample)");
        }
    }

    @Test
    void saturdaysBusierThanSundays() {
        Map<DayOfWeek, Long> perWeekday = SampleHistoryPlan.generate(MERCHANT, 3, FIRST, LAST, ZONE).payments().stream()
                .collect(Collectors.groupingBy(p -> p.createdAt().atZone(ZONE).getDayOfWeek(), Collectors.counting()));
        assertThat(perWeekday.get(DayOfWeek.SATURDAY)).isGreaterThan(perWeekday.get(DayOfWeek.SUNDAY) * 3 / 2);
    }

    @Test
    void mixesMethodsDeclinesRefundsAndExpiredPix() {
        var payments = SampleHistoryPlan.generate(MERCHANT, 5, FIRST, LAST, ZONE).payments();
        var statuses = payments.stream().map(PlannedPayment::status).collect(Collectors.toSet());
        assertThat(statuses).contains(PaymentStatus.CAPTURED, PaymentStatus.PAID, PaymentStatus.DECLINED,
                PaymentStatus.PENDING, PaymentStatus.REFUNDED, PaymentStatus.PARTIALLY_REFUNDED);
        long pix = payments.stream().filter(p -> p.method() == PaymentMethod.PIX).count();
        assertThat(pix * 100 / payments.size()).isBetween(45L, 65L);
        assertThat(payments.stream().filter(p -> p.status() == PaymentStatus.DECLINED).map(PlannedPayment::declineReason)
                .collect(Collectors.toSet())).hasSizeGreaterThan(1);
        assertThat(payments.size()).isBetween(90 * 8, 90 * 25);
    }
}
