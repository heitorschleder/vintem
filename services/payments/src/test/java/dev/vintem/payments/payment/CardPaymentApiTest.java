package dev.vintem.payments.payment;

import static dev.vintem.payments.PaymentsApi.cardRequest;
import static dev.vintem.payments.PaymentsApi.key;
import static dev.vintem.payments.PaymentsApi.problem;
import static dev.vintem.payments.PaymentsApi.problemType;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import dev.vintem.payments.PaymentsApi;
import dev.vintem.payments.PaymentsTestBase;
import dev.vintem.payments.card.SandboxCards;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;

class CardPaymentApiTest extends PaymentsTestBase {

    @Autowired
    TestRestTemplate http;

    @Autowired
    JdbcClient jdbc;

    PaymentsApi api;

    @BeforeEach
    void setUp() {
        api = new PaymentsApi(http);
    }

    @Test
    void approvedCardIsAuthorizedAndTheNumberIsNeverStored() {
        ResponseEntity<JsonNode> response = api.post("/payments/card", key(), cardRequest(1500, SandboxCards.APPROVED));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        JsonNode body = response.getBody();
        assertThat(body.get("status").asText()).isEqualTo("AUTHORIZED");
        assertThat(body.get("amountMinor").asLong()).isEqualTo(1500);
        assertThat(body.get("capturedMinor").asLong()).isZero();
        assertThat(body.get("card").get("last4").asText()).isEqualTo("1111");
        assertThat(body.toString()).doesNotContain(SandboxCards.APPROVED);
        UUID id = UUID.fromString(body.get("id").asText());
        String row = jdbc.sql("SELECT row_to_json(p)::text FROM payment p WHERE id = :id").param("id", id).query(String.class).single();
        assertThat(row).doesNotContain(SandboxCards.APPROVED);
        assertThat(api.get("/payments/" + id).getBody().get("status").asText()).isEqualTo("AUTHORIZED");
        assertThat(eventTypes(id)).containsExactly("payment.authorized");
    }

    @Test
    void declinedCardIsRecordedAsDeclined() {
        ResponseEntity<JsonNode> response = api.post("/payments/card", key(), cardRequest(1500, SandboxCards.INSUFFICIENT_FUNDS));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(response.getBody().get("status").asText()).isEqualTo("DECLINED");
        assertThat(response.getBody().get("declineReason").asText()).isEqualTo("insufficient_funds");
        assertThat(eventTypes(PaymentsApi.id(response))).containsExactly("payment.declined");
    }

    @Test
    void invalidRequestsAreRejectedWithoutARow() {
        long before = paymentCount();

        var luhn = api.post("/payments/card", key(), cardRequest(1500, "4111111111111112"));
        assertThat(luhn.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(problemType(luhn)).isEqualTo(problem("validation"));

        var usd = cardRequest(1500, SandboxCards.APPROVED);
        usd.put("currency", "USD");
        assertThat(problemType(api.post("/payments/card", key(), usd))).isEqualTo(problem("unsupported-currency"));

        var zero = api.post("/payments/card", key(), cardRequest(0, SandboxCards.APPROVED));
        assertThat(zero.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);

        var noKey = api.post("/payments/card", null, cardRequest(1500, SandboxCards.APPROVED));
        assertThat(noKey.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

        assertThat(paymentCount()).isEqualTo(before);
    }

    @Test
    void sameKeyReplaysTheFirstResponse() {
        String key = key();
        var first = api.post("/payments/card", key, cardRequest(1500, SandboxCards.APPROVED));
        var second = api.post("/payments/card", key, cardRequest(1500, SandboxCards.APPROVED));

        assertThat(second.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(second.getHeaders().getFirst("Idempotent-Replayed")).isEqualTo("true");
        assertThat(first.getHeaders().getFirst("Idempotent-Replayed")).isNull();
        assertThat(second.getBody()).isEqualTo(first.getBody());
        assertThat(eventTypes(PaymentsApi.id(first))).hasSize(1);

        var different = api.post("/payments/card", key, cardRequest(1600, SandboxCards.APPROVED));
        assertThat(different.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(problemType(different)).isEqualTo(problem("idempotency-conflict"));
    }

    @Test
    void sameKeyWithAnotherCardSharingLast4IsAConflict() {
        String key = key();
        var first = api.post("/payments/card", key, cardRequest(1500, SandboxCards.APPROVED));
        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.CREATED);

        // Same last four, expiry and holder; a different card.
        var otherCard = api.post("/payments/card", key, cardRequest(1500, SandboxCards.fresh(SandboxCards.APPROVED)));
        assertThat(otherCard.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(problemType(otherCard)).isEqualTo(problem("idempotency-conflict"));

        var sameCard = api.post("/payments/card", key, cardRequest(1500, SandboxCards.APPROVED));
        assertThat(sameCard.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(sameCard.getHeaders().getFirst("Idempotent-Replayed")).isEqualTo("true");
    }

    @Test
    void unknownPaymentIs404() {
        var response = api.get("/payments/" + UUID.randomUUID());
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(problemType(response)).isEqualTo(problem("payment-not-found"));
    }

    private long paymentCount() {
        return jdbc.sql("SELECT count(*) FROM payment").query(Long.class).single();
    }

    private List<String> eventTypes(UUID paymentId) {
        return jdbc.sql("SELECT type FROM outbox_message WHERE message_key = CAST(:id AS text) ORDER BY id")
                .param("id", paymentId)
                .query(String.class)
                .list();
    }
}
