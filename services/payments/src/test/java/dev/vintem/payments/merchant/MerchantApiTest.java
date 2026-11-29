package dev.vintem.payments.merchant;

import static dev.vintem.payments.PaymentsApi.problem;
import static dev.vintem.payments.PaymentsApi.problemType;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import dev.vintem.payments.PaymentsApi;
import dev.vintem.payments.PaymentsTestBase;
import dev.vintem.payments.TestMerchants;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;

class MerchantApiTest extends PaymentsTestBase {

    @Autowired
    TestRestTemplate http;

    @Test
    void returnsTheMerchantOfTheKeyAndTheKeyId() {
        var merchant = TestMerchants.create(http);
        JsonNode second = new PaymentsApi(http, merchant.apiKey())
                .post("/api-keys", null, Map.of("label", "Dashboard")).getBody();

        var response = new PaymentsApi(http, second.get("key").asText()).get("/merchant");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode body = response.getBody();
        assertThat(body.get("id").asText()).isEqualTo(merchant.id().toString());
        assertThat(body.get("name").asText()).isEqualTo("Test merchant");
        assertThat(body.get("ledgerAccountId").asText()).isEqualTo(merchant.ledgerAccountId().toString());
        assertThat(body.get("apiKeyId").asText()).isEqualTo(second.get("id").asText());
        assertThat(body.has("createdAt")).isTrue();
    }

    @Test
    void requiresAKey() {
        var response = http.getForEntity("/merchant", JsonNode.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(problemType(response)).isEqualTo(problem("unauthenticated"));
    }
}
