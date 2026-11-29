package dev.vintem.payments.card;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.YearMonth;
import org.junit.jupiter.api.Test;

class SandboxCardProcessorTest {

    static final YearMonth TODAY = YearMonth.of(2026, 11);
    final SandboxCardProcessor processor = new SandboxCardProcessor();

    static CardDetails card(String number, YearMonth expiry) {
        return new CardDetails(number, expiry.getMonthValue(), expiry.getYear(), "123", "Ana Lima");
    }

    @Test
    void approvesAValidCard() {
        var result = processor.authorize(card("4111111111111111", TODAY.plusYears(2)), TODAY);
        assertThat(result.approved()).isTrue();
        assertThat(result.declineReason()).isNull();
        assertThat(result.last4()).isEqualTo("1111");
    }

    @Test
    void declinesByTestNumberSuffix() {
        var doNotHonor = processor.authorize(card(SandboxCards.DO_NOT_HONOR, TODAY.plusYears(1)), TODAY);
        assertThat(doNotHonor.approved()).isFalse();
        assertThat(doNotHonor.declineReason()).isEqualTo("do_not_honor");
        assertThat(doNotHonor.last4()).isEqualTo("0005");

        var noFunds = processor.authorize(card(SandboxCards.INSUFFICIENT_FUNDS, TODAY.plusYears(1)), TODAY);
        assertThat(noFunds.declineReason()).isEqualTo("insufficient_funds");
    }

    @Test
    void declinesExpiredCardsButAcceptsTheCurrentMonth() {
        assertThat(processor.authorize(card("4111111111111111", TODAY.minusMonths(1)), TODAY).declineReason())
                .isEqualTo("expired_card");
        assertThat(processor.authorize(card("4111111111111111", TODAY), TODAY).approved()).isTrue();
    }
}
