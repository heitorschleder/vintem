package dev.vintem.payments.payment;

import static dev.vintem.payments.PaymentsApi.key;
import static dev.vintem.payments.PaymentsApi.pixRequest;
import static dev.vintem.payments.PaymentsApi.problem;
import static dev.vintem.payments.PaymentsApi.problemType;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import dev.vintem.payments.PaymentsApi;
import dev.vintem.payments.PaymentsTestBase;
import dev.vintem.payments.card.SandboxCards;
import dev.vintem.payments.ledger.LedgerBalances;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class CardLifecycleApiTest extends PaymentsTestBase {

    static final UUID MERCHANT_ID = UUID.fromString(MERCHANT);
    static final UUID CARD_CLEARING = UUID.fromString("00000000-0000-4000-8000-000000000005");
    static final UUID PIX_CLEARING = UUID.fromString("00000000-0000-4000-8000-000000000006");

    @Autowired
    TestRestTemplate http;

    PaymentsApi api;

    @BeforeEach
    void setUp() {
        api = new PaymentsApi(http);
    }

    @Test
    void captureVoidAndRefundFollowTheStateMachine() {
        long merchantBefore = LedgerBalances.of(MERCHANT_ID);
        long clearingBefore = LedgerBalances.of(CARD_CLEARING);
        UUID id = api.authorize(1000);

        ResponseEntity<JsonNode> captured = api.post(path(id, "capture"), key(), Map.of("amountMinor", 600));
        assertThat(captured.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(captured.getBody().get("status").asText()).isEqualTo("CAPTURED");
        assertThat(captured.getBody().get("capturedMinor").asLong()).isEqualTo(600);
        assertThat(LedgerBalances.of(MERCHANT_ID)).isEqualTo(merchantBefore + 600);
        assertThat(LedgerBalances.of(CARD_CLEARING)).isEqualTo(clearingBefore + 600);

        var captureAgain = api.post(path(id, "capture"), key(), null);
        assertThat(captureAgain.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(problemType(captureAgain)).isEqualTo(problem("invalid-state"));

        var voidCaptured = api.post(path(id, "void"), key(), null);
        assertThat(voidCaptured.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);

        var partial = api.post(path(id, "refunds"), key(), Map.of("amountMinor", 200));
        assertThat(partial.getBody().get("status").asText()).isEqualTo("PARTIALLY_REFUNDED");
        assertThat(LedgerBalances.of(MERCHANT_ID)).isEqualTo(merchantBefore + 400);

        var rest = api.post(path(id, "refunds"), key(), Map.of("amountMinor", 400));
        assertThat(rest.getBody().get("status").asText()).isEqualTo("REFUNDED");
        assertThat(rest.getBody().get("refundedMinor").asLong()).isEqualTo(600);
        assertThat(LedgerBalances.of(MERCHANT_ID)).isEqualTo(merchantBefore);
        assertThat(LedgerBalances.of(CARD_CLEARING)).isEqualTo(clearingBefore);

        var oneMore = api.post(path(id, "refunds"), key(), Map.of("amountMinor", 1));
        assertThat(oneMore.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void cannotCaptureMoreThanAuthorized() {
        UUID id = api.authorize(1000);
        var response = api.post(path(id, "capture"), key(), Map.of("amountMinor", 1001));
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(problemType(response)).isEqualTo(problem("amount-exceeds-available"));
    }

    @Test
    void cannotRefundMoreThanCaptured() {
        UUID id = api.captured(500);
        var response = api.post(path(id, "refunds"), key(), Map.of("amountMinor", 501));
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(problemType(response)).isEqualTo(problem("amount-exceeds-available"));
    }

    @Test
    void voidReleasesAnAuthorizationWithoutMovingMoney() {
        long merchantBefore = LedgerBalances.of(MERCHANT_ID);
        UUID id = api.authorize(700);

        var voided = api.post(path(id, "void"), key(), null);

        assertThat(voided.getBody().get("status").asText()).isEqualTo("VOIDED");
        assertThat(LedgerBalances.of(MERCHANT_ID)).isEqualTo(merchantBefore);
        assertThat(api.post(path(id, "capture"), key(), null).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void declinedPaymentsCannotBeCapturedOrRefunded() {
        UUID id = PaymentsApi.id(api.post("/payments/card", key(), PaymentsApi.cardRequest(900, SandboxCards.DO_NOT_HONOR)));
        assertThat(api.post(path(id, "capture"), key(), null).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(api.post(path(id, "refunds"), key(), Map.of("amountMinor", 1)).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void retriedRefundMovesMoneyOnce() {
        long merchantBefore = LedgerBalances.of(MERCHANT_ID);
        UUID id = api.captured(800);
        String key = key();

        var first = api.post(path(id, "refunds"), key, Map.of("amountMinor", 300));
        var retry = api.post(path(id, "refunds"), key, Map.of("amountMinor", 300));

        assertThat(retry.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(retry.getHeaders().getFirst("Idempotent-Replayed")).isEqualTo("true");
        assertThat(retry.getBody()).isEqualTo(first.getBody());
        assertThat(LedgerBalances.of(MERCHANT_ID)).isEqualTo(merchantBefore + 500);
    }

    @Test
    void pixRefundReturnsMoneyThroughThePixSettlementAccount() {
        long clearingBefore = LedgerBalances.of(PIX_CLEARING);
        JsonNode charge = api.post("/payments/pix", key(), pixRequest(2500)).getBody();
        api.post("/sandbox/pix/" + charge.get("pix").get("txid").asText() + "/pay", null, null);

        var refund = api.post(path(UUID.fromString(charge.get("id").asText()), "refunds"), key(), Map.of("amountMinor", 1000));

        assertThat(refund.getBody().get("status").asText()).isEqualTo("PARTIALLY_REFUNDED");
        assertThat(LedgerBalances.of(PIX_CLEARING)).isEqualTo(clearingBefore + 1500);
    }

    @Test
    void pixChargesCannotBeCapturedLikeCards() {
        UUID id = PaymentsApi.id(api.post("/payments/pix", key(), pixRequest(100)));
        assertThat(api.post(path(id, "capture"), key(), null).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    }

    private static String path(UUID id, String action) {
        return "/payments/" + id + "/" + action;
    }
}
