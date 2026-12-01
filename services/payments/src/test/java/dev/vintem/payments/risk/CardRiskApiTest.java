package dev.vintem.payments.risk;

import static dev.vintem.payments.PaymentsApi.cardRequest;
import static dev.vintem.payments.PaymentsApi.key;
import static dev.vintem.payments.PaymentsApi.pixRequest;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import dev.vintem.payments.MutableClock;
import dev.vintem.payments.PaymentsApi;
import dev.vintem.payments.card.SandboxCards;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;

class CardRiskApiTest extends RiskTestBase {

    @Autowired
    TestRestTemplate http;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    MutableClock clock;

    PaymentsApi api;

    @BeforeEach
    void setUp() {
        api = new PaymentsApi(http);
    }

    @AfterEach
    void resetClock() {
        clock.reset();
    }

    @Test
    void aLowRiskPaymentHasScoreZero() {
        JsonNode payment = card(1500, SandboxCards.fresh(SandboxCards.APPROVED));

        assertThat(payment.get("status").asText()).isEqualTo("AUTHORIZED");
        assertThat(payment.get("risk").get("score").asInt()).isZero();
        assertThat(payment.get("risk").get("signals")).isEmpty();
    }

    @Test
    void aHighAmountAddsFortyButIsStillAuthorized() {
        JsonNode payment = card(500_000, SandboxCards.fresh(SandboxCards.APPROVED));

        assertThat(payment.get("status").asText()).isEqualTo("AUTHORIZED");
        assertThat(payment.get("risk").get("score").asInt()).isEqualTo(40);
        assertThat(rules(payment)).containsExactly("high_amount");
        assertThat(card(499_999, SandboxCards.fresh(SandboxCards.APPROVED)).get("risk").get("score").asInt()).isZero();
    }

    @Test
    void theSixthUseOfACardInTenMinutesTriggersVelocity() {
        String pan = SandboxCards.fresh(SandboxCards.APPROVED);
        for (int i = 0; i < 5; i++) {
            assertThat(rules(card(1000, pan))).isEmpty();
        }

        JsonNode sixth = card(1000, pan);

        assertThat(sixth.get("status").asText()).isEqualTo("AUTHORIZED");
        assertThat(rules(sixth)).containsExactly("card_velocity");
        assertThat(sixth.get("risk").get("score").asInt()).isEqualTo(60);

        clock.advance(Duration.ofMinutes(11));
        assertThat(rules(card(1000, pan))).isEmpty();
    }

    @Test
    void velocityPlusHighAmountDeclines() {
        String pan = SandboxCards.fresh(SandboxCards.APPROVED);
        for (int i = 0; i < 5; i++) {
            card(1000, pan);
        }

        JsonNode payment = card(600_000, pan);

        assertThat(payment.get("status").asText()).isEqualTo("DECLINED");
        assertThat(payment.get("declineReason").asText()).isEqualTo("risk_declined");
        assertThat(payment.get("risk").get("score").asInt()).isEqualTo(100);
    }

    @Test
    void threeProcessorDeclinesBlockTheCardForAnHour() {
        String pan = SandboxCards.fresh(SandboxCards.INSUFFICIENT_FUNDS);
        for (int i = 0; i < 3; i++) {
            assertThat(card(1000, pan).get("declineReason").asText()).isEqualTo("insufficient_funds");
        }

        JsonNode fourth = card(1000, pan);

        assertThat(fourth.get("status").asText()).isEqualTo("DECLINED");
        assertThat(fourth.get("declineReason").asText()).isEqualTo("risk_declined");
        assertThat(rules(fourth)).containsExactly("repeated_declines");
        UUID id = UUID.fromString(fourth.get("id").asText());
        String event = jdbc.sql("SELECT type FROM outbox_message WHERE message_key = CAST(:id AS text)").param("id", id).query(String.class).single();
        assertThat(event).isEqualTo("payment.declined");

        // Risk declines do not count, so the block lifts once the processor declines age out.
        card(1000, pan);
        clock.advance(Duration.ofMinutes(61));
        assertThat(card(1000, pan).get("declineReason").asText()).isEqualTo("insufficient_funds");
    }

    @Test
    void theRowKeepsAFingerprintButNeverTheNumber() {
        String pan = SandboxCards.fresh(SandboxCards.APPROVED);
        UUID id = UUID.fromString(card(1000, pan).get("id").asText());

        String row = jdbc.sql("SELECT row_to_json(p)::text FROM payment p WHERE id = :id").param("id", id).query(String.class).single();
        String fingerprint = jdbc.sql("SELECT card_fingerprint FROM payment WHERE id = :id").param("id", id).query(String.class).single();

        assertThat(row).doesNotContain(pan);
        assertThat(fingerprint).matches("[0-9a-f]{64}");
    }

    @Test
    void pixChargesCarryNoRiskAssessment() {
        JsonNode pix = api.post("/payments/pix", key(), pixRequest(900_000)).getBody();

        assertThat(pix.get("risk").isNull()).isTrue();
    }

    private JsonNode card(long amount, String pan) {
        return api.post("/payments/card", key(), cardRequest(amount, pan)).getBody();
    }

    private static List<String> rules(JsonNode payment) {
        return payment.get("risk").get("signals").findValuesAsText("rule");
    }
}
