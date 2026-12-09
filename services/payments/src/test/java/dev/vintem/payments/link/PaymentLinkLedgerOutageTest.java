package dev.vintem.payments.link;

import static dev.vintem.payments.PaymentsApi.problem;
import static dev.vintem.payments.PaymentsApi.problemType;
import static dev.vintem.payments.link.LinkTestSupport.createLink;
import static dev.vintem.payments.link.LinkTestSupport.key;
import static org.assertj.core.api.Assertions.assertThat;

import dev.vintem.payments.PaymentsApi;
import dev.vintem.payments.PaymentsTestBase;
import dev.vintem.payments.TestMerchants;
import dev.vintem.payments.card.SandboxCards;
import dev.vintem.payments.ledger.LedgerBalances;
import dev.vintem.payments.payment.LedgerOutageTest;
import dev.vintem.payments.payment.PendingOperationResumer;
import java.time.Duration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.annotation.Import;

/** Shares {@link LedgerOutageTest}'s application context (same outage switch), so the suite starts no extra one. */
@Import(LedgerOutageTest.Outage.class)
class PaymentLinkLedgerOutageTest extends PaymentsTestBase {

    @Autowired
    TestRestTemplate http;

    @Autowired
    PendingOperationResumer resumer;

    @AfterEach
    void ledgerBack() {
        LedgerOutageTest.LEDGER_DOWN.set(false);
    }

    @Test
    void cardCaptureFinishedByResumerPaysLink() {
        var merchant = TestMerchants.create(http);
        String id = createLink(new PaymentsApi(http, merchant.apiKey()), 3_000, null);
        var buyer = new LinkTestSupport(http);

        LedgerOutageTest.LEDGER_DOWN.set(true);
        var processing = buyer.card(id, key(), SandboxCards.fresh(SandboxCards.APPROVED));

        assertThat(processing.getStatusCode().value()).isEqualTo(202);
        assertThat(processing.getBody().get("payment").get("status").asText()).isEqualTo("AUTHORIZED");
        assertThat(processing.getBody().get("link").get("status").asText()).isEqualTo("OPEN");
        assertThat(processing.getBody().get("link").get("processing").asBoolean()).isTrue();
        assertThat(buyer.view(id).getBody().get("processing").asBoolean()).isTrue();
        // While the capture is pending nobody else can start paying the link.
        assertThat(problemType(buyer.pix(id))).isEqualTo(problem("payment-link-payment-in-progress"));
        assertThat(problemType(buyer.card(id, key(), SandboxCards.fresh(SandboxCards.APPROVED))))
                .isEqualTo(problem("payment-link-payment-in-progress"));

        LedgerOutageTest.LEDGER_DOWN.set(false);
        assertThat(resumer.resumeDue(Duration.ZERO)).isGreaterThanOrEqualTo(1);

        var paid = buyer.view(id);
        assertThat(LinkTestSupport.status(paid)).isEqualTo("PAID");
        assertThat(paid.getBody().get("processing").asBoolean()).isFalse();
        assertThat(LedgerBalances.of(merchant.ledgerAccountId())).isEqualTo(3_000);
    }
}
