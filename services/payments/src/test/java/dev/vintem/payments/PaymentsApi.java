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
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

/** Thin HTTP helper so API tests read as requests and assertions. */
public final class PaymentsApi {

    private final TestRestTemplate http;

    public PaymentsApi(TestRestTemplate http) {
        this.http = http;
    }

    public static String key() {
        return "test-" + UUID.randomUUID();
    }

    public static Map<String, Object> cardRequest(long amountMinor, String number) {
        YearMonth expiry = YearMonth.now().plusYears(2);
        Map<String, Object> body = new HashMap<>();
        body.put("merchantAccountId", PaymentsTestBase.MERCHANT);
        body.put("amountMinor", amountMinor);
        body.put("currency", "BRL");
        body.put("description", "Order 1001");
        body.put("card", Map.of("number", number, "expMonth", expiry.getMonthValue(), "expYear", expiry.getYear(),
                "cvc", "123", "holderName", "Ana Lima"));
        return body;
    }

    public static Map<String, Object> pixRequest(long amountMinor) {
        Map<String, Object> body = new HashMap<>();
        body.put("merchantAccountId", PaymentsTestBase.MERCHANT);
        body.put("amountMinor", amountMinor);
        body.put("currency", "BRL");
        body.put("description", "Order 2002");
        return body;
    }

    public ResponseEntity<JsonNode> post(String path, String idempotencyKey, Object body) {
        var headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (idempotencyKey != null) {
            headers.set("Idempotency-Key", idempotencyKey);
        }
        return http.postForEntity(path, new HttpEntity<>(body, headers), JsonNode.class);
    }

    public ResponseEntity<JsonNode> get(String path) {
        return http.getForEntity(path, JsonNode.class);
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
