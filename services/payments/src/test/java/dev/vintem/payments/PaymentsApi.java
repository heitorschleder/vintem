package dev.vintem.payments;

import com.fasterxml.jackson.databind.JsonNode;
import dev.vintem.payments.card.SandboxCards;
import java.time.YearMonth;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

/** Thin HTTP helper so API tests read as requests and assertions. */
public final class PaymentsApi {

    /** The sandbox merchant's key, seeded by {@code db/payments-seed}. */
    public static final String SAMPLE_KEY = "vk_test_SamplePadariaCentralSandbox00001";

    private final TestRestTemplate http;
    private final String apiKey;

    /** Calls the API as the sample merchant, whose wallet is {@link PaymentsTestBase#MERCHANT}. */
    public PaymentsApi(TestRestTemplate http) {
        this(http, SAMPLE_KEY);
    }

    public PaymentsApi(TestRestTemplate http, String apiKey) {
        this.http = http;
        this.apiKey = apiKey;
    }

    public static String key() {
        return "test-" + UUID.randomUUID();
    }

    public static Map<String, Object> cardRequest(long amountMinor, String number) {
        YearMonth expiry = YearMonth.now().plusYears(2);
        Map<String, Object> body = new HashMap<>();
        body.put("amountMinor", amountMinor);
        body.put("currency", "BRL");
        body.put("description", "Order 1001");
        body.put("card", Map.of("number", number, "expMonth", expiry.getMonthValue(), "expYear", expiry.getYear(),
                "cvc", "123", "holderName", "Ana Lima"));
        return body;
    }

    public static Map<String, Object> pixRequest(long amountMinor) {
        Map<String, Object> body = new HashMap<>();
        body.put("amountMinor", amountMinor);
        body.put("currency", "BRL");
        body.put("description", "Order 2002");
        return body;
    }

    public ResponseEntity<JsonNode> post(String path, String idempotencyKey, Object body) {
        var headers = authorized();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (idempotencyKey != null) {
            headers.set("Idempotency-Key", idempotencyKey);
        }
        return http.postForEntity(path, new HttpEntity<>(body, headers), JsonNode.class);
    }

    public ResponseEntity<JsonNode> get(String path) {
        return http.exchange(path, HttpMethod.GET, new HttpEntity<>(authorized()), JsonNode.class);
    }

    public ResponseEntity<JsonNode> delete(String path) {
        return http.exchange(path, HttpMethod.DELETE, new HttpEntity<>(authorized()), JsonNode.class);
    }

    private HttpHeaders authorized() {
        var headers = new HttpHeaders();
        headers.setBearerAuth(apiKey);
        return headers;
    }

    /** An AUTHORIZED card payment; returns its id. */
    public UUID authorize(long amountMinor) {
        return id(post("/payments/card", key(), cardRequest(amountMinor, SandboxCards.APPROVED)));
    }

    /** A captured card payment; returns its id. */
    public UUID captured(long amountMinor) {
        UUID id = authorize(amountMinor);
        expect2xx(post("/payments/" + id + "/capture", key(), null));
        return id;
    }

    public static UUID id(ResponseEntity<JsonNode> response) {
        expect2xx(response);
        return UUID.fromString(response.getBody().get("id").asText());
    }

    public static String problemType(ResponseEntity<JsonNode> response) {
        return response.getBody().get("type").asText();
    }

    public static String problem(String slug) {
        return "https://vintem.dev/problems/" + slug;
    }

    private static void expect2xx(ResponseEntity<JsonNode> response) {
        if (!response.getStatusCode().is2xxSuccessful()) {
            throw new IllegalStateException("request failed: " + response.getStatusCode() + " " + response.getBody());
        }
    }
}
