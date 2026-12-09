package dev.vintem.payments.link;

import static dev.vintem.payments.PaymentsApi.problem;
import static dev.vintem.payments.PaymentsApi.problemType;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import dev.vintem.payments.MutableClock;
import dev.vintem.payments.PaymentsApi;
import dev.vintem.payments.PaymentsTestBase;
import dev.vintem.payments.TestMerchants;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.ResponseEntity;

class PaymentLinkApiTest extends PaymentsTestBase {

    @Autowired
    TestRestTemplate http;

    @Autowired
    MutableClock clock;

    @AfterEach
    void resetClock() {
        clock.reset();
    }

    static Map<String, Object> linkRequest(long amountMinor, String description, Instant expiresAt) {
        Map<String, Object> body = new HashMap<>();
        body.put("amountMinor", amountMinor);
        body.put("currency", "BRL");
        body.put("description", description);
        if (expiresAt != null) {
            body.put("expiresAt", expiresAt.toString());
        }
        return body;
    }

    ResponseEntity<JsonNode> create(PaymentsApi api, Map<String, Object> body) {
        return api.post("/payment-links", null, body);
    }

    @Test
    void createsAnOpenLink() {
        Instant expiry = clock.instant().plus(Duration.ofDays(7));
        var response = create(new PaymentsApi(http), linkRequest(4_990, "Cesta de Natal", expiry));

        assertThat(response.getStatusCode().value()).isEqualTo(201);
        JsonNode link = response.getBody();
        String id = link.get("id").asText();
        assertThat(link.get("status").asText()).isEqualTo("OPEN");
        assertThat(link.get("amountMinor").asLong()).isEqualTo(4_990);
        assertThat(link.get("currency").asText()).isEqualTo("BRL");
        assertThat(link.get("description").asText()).isEqualTo("Cesta de Natal");
        assertThat(Instant.parse(link.get("expiresAt").asText())).isEqualTo(expiry);
        assertThat(link.get("url").asText()).endsWith("/pay/" + id);
        assertThat(link.get("paymentId").isNull()).isTrue();
        assertThat(link.get("paidAt").isNull()).isTrue();

        var read = new PaymentsApi(http).get("/payment-links/" + id);
        assertThat(read.getStatusCode().value()).isEqualTo(200);
        assertThat(read.getBody().get("id").asText()).isEqualTo(id);
    }

    @Test
    void aLinkWithoutExpiryNeverExpires() {
        var response = create(new PaymentsApi(http), linkRequest(1_000, "Assinatura", null));
        assertThat(response.getStatusCode().value()).isEqualTo(201);
        assertThat(response.getBody().get("expiresAt").isNull()).isTrue();
    }

    @Test
    void expiryMustBeInTheFutureAndWithinAYear() {
        var api = new PaymentsApi(http);
        var past = create(api, linkRequest(1_000, "Old", clock.instant().minusSeconds(1)));
        assertThat(past.getStatusCode().value()).isEqualTo(422);
        assertThat(problemType(past)).isEqualTo(problem("validation"));

        var far = create(api, linkRequest(1_000, "Far", clock.instant().plus(Duration.ofDays(366))));
        assertThat(far.getStatusCode().value()).isEqualTo(422);
        assertThat(problemType(far)).isEqualTo(problem("validation"));
    }

    @Test
    void amountAndDescriptionAreValidated() {
        var api = new PaymentsApi(http);
        assertThat(create(api, linkRequest(0, "Zero", null)).getStatusCode().value()).isEqualTo(422);
        assertThat(create(api, linkRequest(1_000, " ", null)).getStatusCode().value()).isEqualTo(422);
    }

    @Test
    void onlyBrl() {
        var body = linkRequest(1_000, "Dollars", null);
        body.put("currency", "USD");
        var response = create(new PaymentsApi(http), body);
        assertThat(response.getStatusCode().value()).isEqualTo(422);
        assertThat(problemType(response)).isEqualTo(problem("unsupported-currency"));
    }

    @Test
    void listsNewestFirstWithCursor() {
        var api = new PaymentsApi(http, TestMerchants.create(http).apiKey());
        String first = create(api, linkRequest(100, "First", null)).getBody().get("id").asText();
        clock.advance(Duration.ofSeconds(1));
        String second = create(api, linkRequest(200, "Second", null)).getBody().get("id").asText();
        clock.advance(Duration.ofSeconds(1));
        String third = create(api, linkRequest(300, "Third", null)).getBody().get("id").asText();

        JsonNode page = api.get("/payment-links?limit=2").getBody();
        assertThat(page.get("data")).extracting(n -> n.get("id").asText()).containsExactly(third, second);
        assertThat(page.get("hasMore").asBoolean()).isTrue();

        JsonNode next = api.get("/payment-links?limit=2&startingAfter=" + second).getBody();
        assertThat(next.get("data")).extracting(n -> n.get("id").asText()).containsExactly(first);
        assertThat(next.get("hasMore").asBoolean()).isFalse();
    }

    @Test
    void expiredLinkReadsExpired() {
        var api = new PaymentsApi(http);
        String id = create(api, linkRequest(1_000, "Short", clock.instant().plus(Duration.ofHours(1))))
                .getBody().get("id").asText();
        clock.advance(Duration.ofHours(2));
        assertThat(api.get("/payment-links/" + id).getBody().get("status").asText()).isEqualTo("EXPIRED");
    }

    @Test
    void anotherMerchantsLinkIsNotFound() {
        String id = create(new PaymentsApi(http), linkRequest(1_000, "Mine", null)).getBody().get("id").asText();
        var other = new PaymentsApi(http, TestMerchants.create(http).apiKey());
        var response = other.get("/payment-links/" + id);
        assertThat(response.getStatusCode().value()).isEqualTo(404);
        assertThat(problemType(response)).isEqualTo(problem("payment-link-not-found"));
    }
}
