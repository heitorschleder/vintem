package dev.vintem.payments.payment;

import static dev.vintem.payments.PaymentsApi.cardRequest;
import static dev.vintem.payments.PaymentsApi.key;
import static dev.vintem.payments.PaymentsApi.problem;
import static dev.vintem.payments.PaymentsApi.problemType;
import static org.assertj.core.api.Assertions.assertThat;

import dev.vintem.payments.PaymentsApi;
import dev.vintem.payments.PaymentsTestBase;
import dev.vintem.payments.TestMerchants;
import dev.vintem.payments.card.SandboxCards;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;

class TenantIsolationTest extends PaymentsTestBase {

    @Autowired
    TestRestTemplate http;

    PaymentsApi a;
    PaymentsApi b;
    TestMerchants.TestMerchant merchantB;

    @BeforeEach
    void setUp() {
        a = new PaymentsApi(http, TestMerchants.create(http).apiKey());
        merchantB = TestMerchants.create(http);
        b = new PaymentsApi(http, merchantB.apiKey());
    }

    @Test
    void aMerchantCannotSeeOrTouchAnotherMerchantsPayment() {
        UUID authorized = a.authorize(700);
        UUID captured = a.captured(700);

        for (var response : new Object[] {
                b.get("/payments/" + authorized),
                b.post("/payments/" + authorized + "/capture", key(), null),
                b.post("/payments/" + authorized + "/void", key(), null),
                b.post("/payments/" + captured + "/refunds", key(), Map.of("amountMinor", 100))}) {
            var entity = (org.springframework.http.ResponseEntity<?>) response;
            assertThat(entity.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        }
        assertThat(problemType(b.get("/payments/" + authorized))).isEqualTo(problem("payment-not-found"));
        assertThat(a.get("/payments/" + authorized).getBody().get("status").asText()).isEqualTo("AUTHORIZED");
    }

    @Test
    void idempotencyKeysAreScopedToTheMerchant() {
        String sharedKey = key();
        var body = cardRequest(1200, SandboxCards.APPROVED);

        var first = a.post("/payments/card", sharedKey, body);
        var second = b.post("/payments/card", sharedKey, body);

        assertThat(second.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(second.getHeaders().containsKey("Idempotent-Replayed")).isFalse();
        assertThat(PaymentsApi.id(second)).isNotEqualTo(PaymentsApi.id(first));
        assertThat(second.getBody().get("merchantId").asText()).isEqualTo(merchantB.id().toString());
    }
}
