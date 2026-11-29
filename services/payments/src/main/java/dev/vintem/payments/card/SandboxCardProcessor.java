package dev.vintem.payments.card;

import java.time.YearMonth;
import org.springframework.stereotype.Component;

/**
 * The sandbox acquirer. Decisions are deterministic so tests and demos can pick an outcome:
 * a past expiry declines with {@code expired_card}; numbers ending in 0005 or 0051 decline with the
 * meaning of ISO 8583 response codes 05 and 51. Every other Luhn-valid number is approved.
 */
@Component
public class SandboxCardProcessor {

    public record Authorization(boolean approved, String declineReason, String last4) {}

    public Authorization authorize(CardDetails card, YearMonth today) {
        String last4 = card.number().substring(card.number().length() - 4);
        if (YearMonth.of(card.expYear(), card.expMonth()).isBefore(today)) {
            return declined("expired_card", last4);
        }
        return switch (last4) {
            case "0005" -> declined("do_not_honor", last4);
            case "0051" -> declined("insufficient_funds", last4);
            default -> new Authorization(true, null, last4);
        };
    }

    private static Authorization declined(String reason, String last4) {
        return new Authorization(false, reason, last4);
    }
}
