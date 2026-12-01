package dev.vintem.payments;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import dev.vintem.payments.merchant.CurrentMerchant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

/** The OpenAPI document payments serves at {@code /v3/api-docs}, read without an API key. */
class OpenApiDocumentTest extends PaymentsTestBase {

    @Autowired
    TestRestTemplate http;

    JsonNode doc;

    @BeforeEach
    void fetch() {
        ResponseEntity<JsonNode> response = http.getForEntity("/v3/api-docs", JsonNode.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        doc = response.getBody();
    }

    @Test
    void servesTheDocumentWithoutAnApiKey() {
        assertThat(doc.path("openapi").asText()).startsWith("3.");
        assertThat(doc.path("info").path("title").asText()).isEqualTo("Vintém Payments API");
        assertThat(doc.path("servers").path(0).path("url").asText()).isEqualTo("http://localhost:8411");
    }

    @Test
    void merchantPathsStillNeedAKey() {
        assertThat(http.getForEntity("/payments", String.class).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void listsEveryMerchantPath() {
        List<String> paths = new ArrayList<>();
        doc.path("paths").fieldNames().forEachRemaining(paths::add);

        assertThat(paths).contains("/payments", "/payments/card", "/payments/pix", "/payments/{id}",
                "/payments/{id}/capture", "/payments/{id}/void", "/payments/{id}/refunds", "/payments/{id}/operations",
                "/payments/summary", "/merchant", "/api-keys", "/api-keys/{id}", "/webhook-endpoints",
                "/webhook-endpoints/{id}", "/webhook-deliveries", "/webhook-deliveries/{id}",
                "/webhook-deliveries/{id}/retry", "/risk/blocked-cards", "/risk/blocked-cards/{id}",
                "/sandbox/pix/{txid}/pay", "/admin/merchants");
        assertThat(paths).noneMatch(path -> path.startsWith("/actuator") || path.equals("/error"));
    }

    @Test
    void hidesRequestAttributes() {
        List<String> names = new ArrayList<>();
        operations().forEach(op -> op.path("parameters").forEach(p -> names.add(p.path("name").asText())));

        assertThat(names).isNotEmpty()
                .doesNotContain("merchant", "keyHash", CurrentMerchant.ATTRIBUTE, CurrentMerchant.KEY_HASH);
    }

    @Test
    void declaresBearerApiKey() {
        assertThat(doc.at("/components/securitySchemes/apiKey/type").asText()).isEqualTo("http");
        assertThat(doc.at("/components/securitySchemes/apiKey/scheme").asText()).isEqualTo("bearer");
        assertThat(doc.at("/security/0").has("apiKey")).isTrue();
    }

    List<JsonNode> operations() {
        List<JsonNode> ops = new ArrayList<>();
        doc.path("paths").forEach(item -> item.forEach(ops::add));
        return ops;
    }

    JsonNode operation(String path, String method) {
        return doc.path("paths").path(path).path(method);
    }
}
