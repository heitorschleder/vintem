package dev.vintem.payments.webhook;

import static dev.vintem.payments.PaymentsApi.problem;
import static dev.vintem.payments.PaymentsApi.problemType;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import dev.vintem.payments.PaymentsApi;
import dev.vintem.payments.PaymentsTestBase;
import dev.vintem.payments.TestMerchants;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class WebhookEndpointApiTest extends PaymentsTestBase {

    @Autowired
    TestRestTemplate http;

    PaymentsApi api;

    @BeforeEach
    void setUp() {
        api = new PaymentsApi(http, TestMerchants.create(http).apiKey());
    }

    @Test
    void createsAnEndpointAndShowsItsSecretOnlyOnce() {
        ResponseEntity<JsonNode> created = create("https://shop.example/hooks/vintem");

        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(created.getBody().get("url").asText()).isEqualTo("https://shop.example/hooks/vintem");
        String secret = created.getBody().get("secret").asText();
        assertThat(secret).startsWith("whsec_");

        JsonNode list = api.get("/webhook-endpoints").getBody();
        assertThat(list.get("data")).hasSize(1);
        assertThat(list.get("data").get(0).get("id")).isEqualTo(created.getBody().get("id"));
        assertThat(list.toString()).doesNotContain(secret).doesNotContain("\"secret\"");
    }

    @Test
    void rejectsUrlsThatAreNotPlainHttpOrHttps() {
        for (String url : List.of("ftp://shop.example/hooks", "not a url", "https://user:pw@shop.example/hooks",
                "/relative/path", "https://" + "a".repeat(2050) + ".example")) {
            var response = create(url);
            assertThat(response.getStatusCode()).as(url).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
            assertThat(problemType(response)).isEqualTo(problem("validation"));
        }
        assertThat(create("http://localhost:9000/hooks").getStatusCode()).isEqualTo(HttpStatus.CREATED);
    }

    @Test
    void aMerchantHasAtMostFiveEndpoints() {
        for (int i = 0; i < 5; i++) {
            assertThat(create("https://shop.example/hooks/" + i).getStatusCode()).isEqualTo(HttpStatus.CREATED);
        }

        var sixth = create("https://shop.example/hooks/6");

        assertThat(sixth.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(problemType(sixth)).isEqualTo(problem("endpoint-limit"));
    }

    @Test
    void deletedEndpointsLeaveTheListAndFreeASlot() {
        String id = create("https://shop.example/hooks").getBody().get("id").asText();

        assertThat(api.delete("/webhook-endpoints/" + id).getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);

        assertThat(api.get("/webhook-endpoints").getBody().get("data")).isEmpty();
        assertThat(problemType(api.delete("/webhook-endpoints/" + id))).isEqualTo(problem("endpoint-not-found"));
    }

    @Test
    void anotherMerchantsEndpointIsNotFound() {
        String id = create("https://shop.example/hooks").getBody().get("id").asText();
        var other = new PaymentsApi(http, TestMerchants.create(http).apiKey());

        var response = other.delete("/webhook-endpoints/" + id);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(problemType(response)).isEqualTo(problem("endpoint-not-found"));
    }

    private ResponseEntity<JsonNode> create(String url) {
        return api.post("/webhook-endpoints", null, Map.of("url", url));
    }
}
