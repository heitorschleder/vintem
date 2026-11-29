package dev.vintem.ledger;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.UUID;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;

/** Thin HTTP helper so API tests read as requests and assertions, not plumbing. */
public final class LedgerApi {

    private final TestRestTemplate http;

    public LedgerApi(TestRestTemplate http) {
        this.http = http;
    }

    public static String uniqueCode(String prefix) {
        return prefix + ":" + UUID.randomUUID();
    }

    public ResponseEntity<JsonNode> createAccount(Map<String, Object> body) {
        return http.postForEntity("/accounts", body, JsonNode.class);
    }

    public UUID createAccount(String type, String currency, boolean allowNegative) {
        var body = Map.<String, Object>of(
                "code", uniqueCode("test"),
                "name", "Test " + type.toLowerCase(),
                "type", type,
                "currency", currency,
                "allowNegative", allowNegative);
        ResponseEntity<JsonNode> response = createAccount(body);
        if (!response.getStatusCode().is2xxSuccessful()) {
            throw new IllegalStateException("account creation failed: " + response.getBody());
        }
        return UUID.fromString(response.getBody().get("id").asText());
    }

    public ResponseEntity<JsonNode> getAccount(Object id) {
        return http.getForEntity("/accounts/" + id, JsonNode.class);
    }

    public long balanceOf(UUID accountId) {
        return getAccount(accountId).getBody().get("balanceMinor").asLong();
    }

    public ResponseEntity<JsonNode> postEntry(String idempotencyKey, Object body) {
        var headers = new HttpHeaders();
        if (idempotencyKey != null) {
            headers.set("Idempotency-Key", idempotencyKey);
        }
        return http.postForEntity("/journal-entries", new HttpEntity<>(body, headers), JsonNode.class);
    }

    public ResponseEntity<JsonNode> get(String path) {
        return http.getForEntity(path, JsonNode.class);
    }

    public static String problemType(ResponseEntity<JsonNode> response) {
        return response.getBody().get("type").asText();
    }

    public static String problem(String slug) {
        return "https://vintem.dev/problems/" + slug;
    }
}
