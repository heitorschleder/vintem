package dev.vintem.payments.risk;

import static dev.vintem.payments.PaymentsApi.cardRequest;
import static dev.vintem.payments.PaymentsApi.key;
import static dev.vintem.payments.PaymentsApi.pixRequest;
import static dev.vintem.payments.PaymentsApi.problem;
import static dev.vintem.payments.PaymentsApi.problemType;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import dev.vintem.payments.PaymentsApi;
import dev.vintem.payments.TestMerchants;
import dev.vintem.payments.card.SandboxCards;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class BlockedCardApiTest extends RiskTestBase {

    @Autowired
    TestRestTemplate http;

    PaymentsApi api;

    @BeforeEach
    void setUp() {
        api = new PaymentsApi(http, TestMerchants.create(http).apiKey());
    }

    @Test
    void blockingACardDeclinesItsNextPaymentsForThisMerchantOnly() {
        String pan = SandboxCards.fresh(SandboxCards.APPROVED);
        UUID first = PaymentsApi.id(api.post("/payments/card", key(), cardRequest(1000, pan)));

        ResponseEntity<JsonNode> blocked = block(first, "Chargeback reported by cardholder");

        assertThat(blocked.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(blocked.getBody().get("cardLast4").asText()).isEqualTo(pan.substring(12));
        assertThat(blocked.getBody().get("reason").asText()).isEqualTo("Chargeback reported by cardholder");
        JsonNode next = api.post("/payments/card", key(), cardRequest(1000, pan)).getBody();
        assertThat(next.get("status").asText()).isEqualTo("DECLINED");
        assertThat(next.get("declineReason").asText()).isEqualTo("risk_declined");
        assertThat(next.get("risk").get("signals").findValuesAsText("rule")).containsExactly("blocked_card");

        var otherMerchant = new PaymentsApi(http, TestMerchants.create(http).apiKey());
        assertThat(otherMerchant.post("/payments/card", key(), cardRequest(1000, pan)).getBody().get("status").asText())
                .isEqualTo("AUTHORIZED");
    }

    @Test
    void blockingTheSameCardTwiceReturnsTheExistingEntry() {
        UUID payment = api.authorize(1000);
        String pan = SandboxCards.fresh(SandboxCards.APPROVED);
        UUID samePan1 = PaymentsApi.id(api.post("/payments/card", key(), cardRequest(1000, pan)));
        UUID samePan2 = PaymentsApi.id(api.post("/payments/card", key(), cardRequest(2000, pan)));

        var first = block(samePan1, "fraud");
        var second = block(samePan2, "fraud again");

        assertThat(second.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(second.getBody().get("id")).isEqualTo(first.getBody().get("id"));
        assertThat(block(payment, "other card").getStatusCode()).isEqualTo(HttpStatus.CREATED);
    }

    @Test
    void unblockingAuthorizesTheCardAgain() {
        String pan = SandboxCards.fresh(SandboxCards.APPROVED);
        UUID payment = PaymentsApi.id(api.post("/payments/card", key(), cardRequest(1000, pan)));
        String id = block(payment, "mistake").getBody().get("id").asText();

        assertThat(api.get("/risk/blocked-cards").getBody().get("data").findValuesAsText("id")).containsExactly(id);
        assertThat(api.delete("/risk/blocked-cards/" + id).getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);

        assertThat(api.get("/risk/blocked-cards").getBody().get("data")).isEmpty();
        assertThat(api.post("/payments/card", key(), cardRequest(1000, pan)).getBody().get("status").asText())
                .isEqualTo("AUTHORIZED");
        assertThat(problemType(api.delete("/risk/blocked-cards/" + id))).isEqualTo(problem("blocked-card-not-found"));
    }

    @Test
    void onlyTheMerchantsOwnCardPaymentsCanBeBlocked() {
        UUID pix = PaymentsApi.id(api.post("/payments/pix", key(), pixRequest(1000)));
        UUID foreign = new PaymentsApi(http).authorize(1000);

        var pixBlock = block(pix, "x");
        assertThat(pixBlock.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(problemType(pixBlock)).isEqualTo(problem("validation"));
        assertThat(problemType(block(foreign, "x"))).isEqualTo(problem("payment-not-found"));
        assertThat(block(UUID.randomUUID(), " ").getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
    }

    private ResponseEntity<JsonNode> block(UUID paymentId, String reason) {
        return api.post("/risk/blocked-cards", null, Map.of("paymentId", paymentId.toString(), "reason", reason));
    }
}
