package dev.vintem.payments.sample;

import dev.vintem.payments.payment.PaymentMethod;
import dev.vintem.payments.payment.PaymentOperation;
import dev.vintem.payments.payment.PaymentStatus;
import java.nio.charset.StandardCharsets;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.UUID;

/**
 * A sample payment history for a small bakery, generated from a seed (ADR 0024). Pure: the same seed and
 * window always give the same payments, ids included, so an interrupted run can be resumed and a printed
 * seed reproduces a demo. Every amount is integer minor units.
 */
public record SampleHistoryPlan(long seed, LocalDate firstDay, LocalDate lastDay, ZoneId zone, List<PlannedPayment> payments) {

    /** A payment as it ends up, with the money-moving operations that got it there, oldest first. */
    public record PlannedPayment(UUID id, PaymentMethod method, PaymentStatus status, long amountMinor, long capturedMinor,
            long refundedMinor, String description, String cardLast4, String declineReason, Instant createdAt,
            Instant pixExpiresAt, List<PlannedOperation> operations) {

        /** When the payment last changed: its last operation, or its creation. */
        public Instant updatedAt() {
            return operations.isEmpty() ? createdAt : operations.getLast().at();
        }
    }

    public record PlannedOperation(UUID id, PaymentOperation.Type type, long amountMinor, Instant at) {}

    /** Busier towards the weekend, quiet on Sundays: a neighbourhood bakery. */
    private static final Map<DayOfWeek, Double> WEEKDAY = Map.of(
            DayOfWeek.MONDAY, 0.8, DayOfWeek.TUESDAY, 0.9, DayOfWeek.WEDNESDAY, 1.0, DayOfWeek.THURSDAY, 1.0,
            DayOfWeek.FRIDAY, 1.3, DayOfWeek.SATURDAY, 1.5, DayOfWeek.SUNDAY, 0.6);
    private static final double BASE_PER_DAY = 14;
    /** Opening hours, as weights per hour from 07:00: morning bread, lunch, the afternoon coffee. */
    private static final int OPENS_AT = 7;
    private static final int[] HOUR_WEIGHTS = {9, 8, 5, 4, 5, 6, 4, 4, 5, 7, 8, 6, 3};
    private static final String[] CARDS = {"1111", "4242", "5100"};
    private static final String[] DECLINES = {"do_not_honor", "insufficient_funds", "expired_card", "risk_declined"};
    private static final Duration PIX_EXPIRY = Duration.ofMinutes(30);

    /** How many days of history a seed asks for when the caller does not say: 30 to 90. */
    public static int daysFor(long seed) {
        return new SplittableRandom(seed).nextInt(30, 91);
    }

    /**
     * The merchant is part of every id, so two merchants can use the same seed: same payments, their own rows and
     * ledger keys.
     */
    public static SampleHistoryPlan generate(UUID merchantId, long seed, LocalDate firstDay, LocalDate lastDay, ZoneId zone) {
        var random = new SplittableRandom(seed ^ 0x5DEECE66DL);
        Instant end = lastDay.plusDays(1).atStartOfDay(zone).toInstant();
        long totalDays = ChronoUnit.DAYS.between(firstDay, lastDay) + 1;
        var payments = new ArrayList<PlannedPayment>();
        int number = 1000;
        for (LocalDate day = firstDay; !day.isAfter(lastDay); day = day.plusDays(1)) {
            double growth = 0.85 + 0.3 * ChronoUnit.DAYS.between(firstDay, day) / Math.max(1, totalDays - 1);
            double noise = 0.7 + 0.6 * random.nextDouble();
            long count = Math.round(BASE_PER_DAY * WEEKDAY.get(day.getDayOfWeek()) * growth * noise);
            var times = new ArrayList<Instant>();
            for (int i = 0; i < count; i++) {
                times.add(day.atTime(LocalTime.of(hour(random), random.nextInt(60), random.nextInt(60))).atZone(zone).toInstant());
            }
            times.sort(Comparator.naturalOrder());
            for (Instant createdAt : times) {
                number++;
                payments.add(payment(random, new Ids(merchantId, seed, number), number, createdAt, end));
            }
        }
        payments.sort(Comparator.comparing(PlannedPayment::createdAt));
        return new SampleHistoryPlan(seed, firstDay, lastDay, zone, List.copyOf(payments));
    }

    private static PlannedPayment payment(SplittableRandom random, Ids ids, int number, Instant createdAt, Instant end) {
        long amount = amount(random);
        String description = "Counter sale " + number + " (sample)";
        var operations = new ArrayList<PlannedOperation>();
        if (random.nextDouble() < 0.55) {
            if (random.nextDouble() < 0.1) {
                return new PlannedPayment(ids.payment(), PaymentMethod.PIX, PaymentStatus.PENDING, amount, 0, 0, description,
                        null, null, createdAt, createdAt.plus(PIX_EXPIRY), List.of());
            }
            Instant paidAt = createdAt.plusSeconds(60 + random.nextInt(14 * 60));
            operations.add(new PlannedOperation(ids.operation("settlement"), PaymentOperation.Type.PIX_SETTLEMENT, amount, paidAt));
            return settled(random, ids, PaymentMethod.PIX, PaymentStatus.PAID, amount, description, null, createdAt,
                    createdAt.plus(PIX_EXPIRY), operations, end);
        }
        String last4 = CARDS[random.nextInt(CARDS.length)];
        double outcome = random.nextDouble();
        if (outcome < 0.08) {
            String reason = DECLINES[random.nextInt(DECLINES.length)];
            return new PlannedPayment(ids.payment(), PaymentMethod.CARD, PaymentStatus.DECLINED, amount, 0, 0, description,
                    reason.equals("expired_card") ? "0002" : last4, reason, createdAt, null, List.of());
        }
        if (outcome < 0.10) {
            return new PlannedPayment(ids.payment(), PaymentMethod.CARD, PaymentStatus.VOIDED, amount, 0, 0, description,
                    last4, null, createdAt, null, List.of());
        }
        Instant capturedAt = createdAt.plusSeconds(random.nextInt(20 * 60));
        operations.add(new PlannedOperation(ids.operation("capture"), PaymentOperation.Type.CAPTURE, amount, capturedAt));
        return settled(random, ids, PaymentMethod.CARD, PaymentStatus.CAPTURED, amount, description, last4, createdAt, null,
                operations, end);
    }

    /** A captured card payment or a paid Pix charge; one in 25 is refunded later, in full or in part. */
    private static PlannedPayment settled(SplittableRandom random, Ids ids, PaymentMethod method, PaymentStatus status, long amount,
            String description, String last4, Instant createdAt, Instant pixExpiresAt, List<PlannedOperation> operations, Instant end) {
        long refunded = 0;
        if (random.nextDouble() < 0.04) {
            Instant refundAt = operations.getLast().at().plusSeconds(3600 + random.nextInt(3 * 24 * 3600));
            if (refundAt.isBefore(end)) {
                boolean full = random.nextBoolean() || amount < 200;
                refunded = full ? amount : 10 * (1 + random.nextLong(amount / 10 - 1));
                operations.add(new PlannedOperation(ids.operation("refund"), PaymentOperation.Type.REFUND, refunded, refundAt));
                status = full ? PaymentStatus.REFUNDED : PaymentStatus.PARTIALLY_REFUNDED;
            }
        }
        return new PlannedPayment(ids.payment(), method, status, amount, amount, refunded, description, last4, null, createdAt,
                pixExpiresAt, List.copyOf(operations));
    }

    private static int hour(SplittableRandom random) {
        int total = 0;
        for (int weight : HOUR_WEIGHTS) {
            total += weight;
        }
        int pick = random.nextInt(total);
        for (int i = 0; i < HOUR_WEIGHTS.length; i++) {
            pick -= HOUR_WEIGHTS[i];
            if (pick < 0) {
                return OPENS_AT + i;
            }
        }
        throw new IllegalStateException("unreachable");
    }

    /** R$ 6,00 to R$ 180,00, most sales between R$ 12 and R$ 60, in 10-cent steps. */
    private static long amount(SplittableRandom random) {
        double skewed = Math.pow(random.nextDouble(), 2.2);
        long reais10 = 60 + Math.round(skewed * (1800 - 60));
        return reais10 * 10;
    }

    /** Ids derived from the merchant and the seed, so a resumed run writes the same rows and ledger keys. */
    private record Ids(UUID merchantId, long seed, int number) {
        UUID payment() {
            return of("payment");
        }

        UUID operation(String role) {
            return of(role);
        }

        private UUID of(String role) {
            return UUID.nameUUIDFromBytes(("sample:" + merchantId + ":" + seed + ":" + number + ":" + role).getBytes(StandardCharsets.UTF_8));
        }
    }
}
