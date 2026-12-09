package dev.vintem.payments.payment;

import dev.vintem.payments.error.PaymentException;
import java.time.Instant;
import java.util.Arrays;

/** Optional filters of the payments list and the CSV export. Each is ignored when null. */
record PaymentFilter(Instant from, Instant to, PaymentMethod method, PaymentStatus status) {

    static final PaymentFilter NONE = new PaymentFilter(null, null, null, null);

    /** Parses the query parameters; unknown names give a validation problem rather than a 400 without a body. */
    static PaymentFilter of(Instant from, Instant to, String method, String status) {
        if (from != null && to != null && !from.isBefore(to)) {
            throw PaymentException.validation("from must be before to");
        }
        return new PaymentFilter(from, to, parse(PaymentMethod.class, "method", method), parse(PaymentStatus.class, "status", status));
    }

    private static <E extends Enum<E>> E parse(Class<E> type, String name, String value) {
        if (value == null || value.isEmpty()) {
            return null;
        }
        try {
            return Enum.valueOf(type, value);
        } catch (IllegalArgumentException e) {
            throw PaymentException.validation(name + " must be one of " + Arrays.toString(type.getEnumConstants()));
        }
    }
}
