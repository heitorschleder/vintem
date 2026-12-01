package dev.vintem.payments.payment;

import static dev.vintem.payments.PaymentsApi.key;
import static dev.vintem.payments.PaymentsApi.problem;
import static dev.vintem.payments.PaymentsApi.problemType;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import dev.vintem.payments.PaymentsApi;
import dev.vintem.payments.PaymentsTestBase;
import dev.vintem.payments.TestMerchants;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;

class PaymentOperationsApiTest extends PaymentsTestBase {

    @Autowired
    TestRestTemplate http;

    @Test
    void listsAPaymentsOperationsOldestFirst() {
        var api = new PaymentsApi(http, TestMerchants.create(http).apiKey());
        UUID id = api.captured(1200);
        PaymentsApi.expect2xx(api.post("/payments/" + id + "/refunds", key(), Map.of("amountMinor", 100)));

        JsonNode data = api.get("/payments/" + id + "/operations").getBody().get("data");

        assertThat(data).hasSize(2);
        assertThat(data.get(0).get("type").asText()).isEqualTo("CAPTURE");
        assertThat(data.get(0).get("amountMinor").asLong()).isEqualTo(1200);
        assertThat(data.get(0).get("status").asText()).isEqualTo("SUCCEEDED");
        assertThat(data.get(0).get("completedAt").isNull()).isFalse();
        assertThat(data.get(1).get("type").asText()).isEqualTo("REFUND");
        assertThat(data.get(1).get("amountMinor").asLong()).isEqualTo(100);
        assertThat(data.get(1).get("status").asText()).isEqualTo("SUCCEEDED");
    }

    @Test
    void anotherMerchantsPaymentIsNotFound() {
        var api = new PaymentsApi(http, TestMerchants.create(http).apiKey());
        UUID foreign = new PaymentsApi(http).captured(100);

        var response = api.get("/payments/" + foreign + "/operations");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(problemType(response)).isEqualTo(problem("payment-not-found"));
    }
}
