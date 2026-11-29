package dev.vintem.payments.merchant;

import static dev.vintem.payments.PaymentsApi.problem;
import static dev.vintem.payments.PaymentsApi.problemType;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import dev.vintem.payments.PaymentsApi;
import dev.vintem.payments.PaymentsTestBase;
import dev.vintem.payments.TestMerchants;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;

class ApiKeyApiTest extends PaymentsTestBase {

    @Autowired
    TestRestTemplate http;

    PaymentsApi api;

    @BeforeEach
    void setUp() {
        api = new PaymentsApi(http, TestMerchants.create(http).apiKey());
    }

    @Test
    void createsAKeyThatWorksAndIsShownOnlyOnce() {
        var created = api.post("/api-keys", null, Map.of("label", "Checkout server"));

        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        String key = created.getBody().get("key").asText();
        assertThat(key).matches("vk_test_[A-Za-z0-9]{32}");
        assertThat(created.getBody().get("label").asText()).isEqualTo("Checkout server");
        assertThat(new PaymentsApi(http, key).get("/payments").getStatusCode()).isEqualTo(HttpStatus.OK);

        JsonNode list = api.get("/api-keys").getBody();
        assertThat(list.get("data")).hasSize(2);
        assertThat(list.toString()).doesNotContain(key).doesNotContain(ApiKeys.hash(key));
        JsonNode listed = list.get("data").findParents("label").stream()
                .filter(k -> k.get("label").asText().equals("Checkout server")).findFirst().orElseThrow();
        assertThat(listed.get("hint").asText()).isEqualTo(key.substring(key.length() - 4));
        assertThat(listed.has("key")).isFalse();
        assertThat(listed.get("revokedAt").isNull()).isTrue();
    }

    @Test
    void lastUsedAtIsRecorded() {
        var created = api.post("/api-keys", null, Map.of("label", "Reporting")).getBody();
        String id = created.get("id").asText();
        new PaymentsApi(http, created.get("key").asText()).get("/payments");

        JsonNode listed = api.get("/api-keys").getBody().get("data").findParents("id").stream()
                .filter(k -> k.get("id").asText().equals(id)).findFirst().orElseThrow();
        assertThat(listed.get("lastUsedAt").isNull()).isFalse();
    }

    @Test
    void revokedKeysStopWorkingButTheLastActiveKeyCannotBeRevoked() {
        var created = api.post("/api-keys", null, Map.of("label", "Temporary")).getBody();
        var temporary = new PaymentsApi(http, created.get("key").asText());

        assertThat(api.delete("/api-keys/" + created.get("id").asText()).getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(temporary.get("/payments").getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        JsonNode revoked = api.get("/api-keys").getBody().get("data").findParents("id").stream()
                .filter(k -> k.get("id").asText().equals(created.get("id").asText())).findFirst().orElseThrow();
        assertThat(revoked.get("revokedAt").isNull()).isFalse();

        String remaining = api.get("/api-keys").getBody().get("data").findParents("revokedAt").stream()
                .filter(k -> k.get("revokedAt").isNull()).findFirst().orElseThrow().get("id").asText();
        var last = api.delete("/api-keys/" + remaining);
        assertThat(last.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(problemType(last)).isEqualTo(problem("last-api-key"));
    }

    @Test
    void anotherMerchantsKeyIsNotFound() {
        var other = new PaymentsApi(http, TestMerchants.create(http).apiKey());
        String otherKeyId = other.get("/api-keys").getBody().get("data").get(0).get("id").asText();

        var response = api.delete("/api-keys/" + otherKeyId);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(problemType(response)).isEqualTo(problem("api-key-not-found"));
    }

    @Test
    void labelIsRequired() {
        var response = api.post("/api-keys", null, Map.of("label", " "));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
    }
}
