package dev.vintem.payments.payment;

import static dev.vintem.payments.PaymentsApi.key;
import static dev.vintem.payments.PaymentsApi.pixRequest;
import static dev.vintem.payments.PaymentsApi.problem;
import static dev.vintem.payments.PaymentsApi.problemType;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import dev.vintem.payments.MutableClock;
import dev.vintem.payments.PaymentsApi;
import dev.vintem.payments.PaymentsTestBase;
import dev.vintem.payments.ledger.LedgerBalances;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;

class PixChargeApiTest extends PaymentsTestBase {

    static final UUID MERCHANT_ID = UUID.fromString(MERCHANT);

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
    void chargeIsPendingWithACopyPastePayload() {
        ResponseEntity<JsonNode> response = api.post("/payments/pix", key(), pixRequest(4590));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        JsonNode body = response.getBody();
        assertThat(body.get("status").asText()).isEqualTo("PENDING");
        assertThat(body.get("card").isNull()).isTrue();
        JsonNode pix = body.get("pix");
        assertThat(pix.get("txid").asText()).matches("[A-Za-z0-9]{25}");
        assertThat(pix.get("copyPaste").asText()).startsWith("000201").contains("540545.90", pix.get("txid").asText());
        assertThat(pix.get("expiresAt").asText()).isNotBlank();
    }

    @Test
    void payingSettlesTheChargeInTheLedgerOnce() {
        long before = LedgerBalances.of(MERCHANT_ID);
        JsonNode charge = api.post("/payments/pix", key(), pixRequest(4590)).getBody();
        String txid = charge.get("pix").get("txid").asText();

        ResponseEntity<JsonNode> paid = api.post("/sandbox/pix/" + txid + "/pay", null, null);

        assertThat(paid.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(paid.getBody().get("status").asText()).isEqualTo("PAID");
        assertThat(paid.getBody().get("capturedMinor").asLong()).isEqualTo(4590);
        assertThat(LedgerBalances.of(MERCHANT_ID)).isEqualTo(before + 4590);
        UUID id = UUID.fromString(charge.get("id").asText());
        assertThat(jdbc.sql("SELECT type FROM outbox_message WHERE message_key = CAST(:id AS text) ORDER BY id").param("id", id).query(String.class).list())
                .containsExactly("payment.pending", "payment.captured");

        ResponseEntity<JsonNode> again = api.post("/sandbox/pix/" + txid + "/pay", null, null);
        assertThat(again.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(problemType(again)).isEqualTo(problem("invalid-state"));
        assertThat(LedgerBalances.of(MERCHANT_ID)).isEqualTo(before + 4590);
    }

    @Test
    void expiredChargeCannotBePaid() {
        var request = pixRequest(1000);
        request.put("expiresInSeconds", 60);
        JsonNode charge = api.post("/payments/pix", key(), request).getBody();
        long before = LedgerBalances.of(MERCHANT_ID);

        clock.advance(Duration.ofSeconds(61));

        assertThat(api.get("/payments/" + charge.get("id").asText()).getBody().get("status").asText()).isEqualTo("EXPIRED");
        ResponseEntity<JsonNode> paid = api.post("/sandbox/pix/" + charge.get("pix").get("txid").asText() + "/pay", null, null);
        assertThat(paid.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(problemType(paid)).isEqualTo(problem("pix-charge-expired"));
        assertThat(LedgerBalances.of(MERCHANT_ID)).isEqualTo(before);
    }

    @Test
    void expiryOutsideTheAllowedRangeIsRejected() {
        var request = pixRequest(1000);
        request.put("expiresInSeconds", 30);
        assertThat(api.post("/payments/pix", key(), request).getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
    }

    @Test
    void unknownTxidIs404() {
        ResponseEntity<JsonNode> response = api.post("/sandbox/pix/NOPE/pay", null, null);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(problemType(response)).isEqualTo(problem("payment-not-found"));
    }
}
