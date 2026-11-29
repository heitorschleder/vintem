package dev.vintem.wallet;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.UUID;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

/** Thin HTTP helper so API tests read as requests and assertions. */
public final class WalletApi {

    private final TestRestTemplate http;
    private final String token;

    /** Calls the API without a session. */
    public WalletApi(TestRestTemplate http) {
        this(http, null);
    }

    public WalletApi(TestRestTemplate http, String token) {
        this.http = http;
        this.token = token;
    }

    public static String key() {
        return "test-" + UUID.randomUUID();
    }

    public ResponseEntity<JsonNode> signIn(String document, String password) {
        return post("/sessions", null, Map.of("document", document, "password", password));
    }

    public ResponseEntity<JsonNode> post(String path, String idempotencyKey, Object body) {
        var headers = headers();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (idempotencyKey != null) {
            headers.set("Idempotency-Key", idempotencyKey);
        }
        return http.postForEntity(path, new HttpEntity<>(body, headers), JsonNode.class);
    }

    public ResponseEntity<JsonNode> get(String path) {
        return http.exchange(path, HttpMethod.GET, new HttpEntity<>(headers()), JsonNode.class);
    }

    public ResponseEntity<JsonNode> delete(String path) {
        return http.exchange(path, HttpMethod.DELETE, new HttpEntity<>(headers()), JsonNode.class);
    }

    public ResponseEntity<JsonNode> transfer(String idempotencyKey, String pixKey, long amountMinor) {
        return post("/pix/transfers", idempotencyKey, Map.of("key", pixKey, "amountMinor", amountMinor));
    }

    public long balance() {
        return get("/me").getBody().get("balanceMinor").asLong();
    }

    private HttpHeaders headers() {
        var headers = new HttpHeaders();
        if (token != null) {
            headers.setBearerAuth(token);
        }
        return headers;
    }

    public static String problemType(ResponseEntity<JsonNode> response) {
        return response.getBody().get("type").asText();
    }

    public static String problem(String slug) {
        return "https://vintem.dev/problems/" + slug;
    }
}
