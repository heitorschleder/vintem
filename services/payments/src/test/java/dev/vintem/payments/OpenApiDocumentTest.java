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
                "/sandbox/pix/{txid}/pay", "/admin/merchants", "/payment-links", "/payment-links/{id}",
                "/public/payment-links/{id}", "/public/payment-links/{id}/pix", "/public/payment-links/{id}/card");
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

    static final List<String> CREATES = List.of("/payments/card", "/payments/pix");
    static final List<String> PAYMENT_ACTIONS = List.of("/payments/{id}/capture", "/payments/{id}/void",
            "/payments/{id}/refunds");

    @Test
    void paymentCreationDocumentsThePaymentBody() {
        for (String path : CREATES) {
            // A replay repeats the first response's status, 201 (CardPaymentApiTest), so there is no 200.
            assertPaymentBody(path, "201");
            assertThat(operation(path, "post").at("/responses/201/headers").has("Idempotent-Replayed")).as(path).isTrue();
            assertThat(operation(path, "post").path("responses").has("200")).as(path).isFalse();
        }
        for (String path : PAYMENT_ACTIONS) {
            assertPaymentBody(path, "200");
        }
    }

    void assertPaymentBody(String path, String status) {
        JsonNode schema = operation(path, "post").at("/responses/" + status + "/content/application~1json/schema");
        assertThat(schema.path("$ref").asText()).as(path + " " + status).endsWith("/PaymentResponse");
        assertThat(schema.has("type")).as(path + " " + status).isFalse();
    }

    @Test
    void idempotencyKeyIsARequiredHeader() {
        for (String path : concat(CREATES, PAYMENT_ACTIONS)) {
            List<JsonNode> keys = new ArrayList<>();
            operation(path, "post").path("parameters").forEach(p -> {
                if (p.path("name").asText().equals("Idempotency-Key")) {
                    keys.add(p);
                }
            });
            assertThat(keys).as(path).hasSize(1);
            assertThat(keys.get(0).path("in").asText()).isEqualTo("header");
            assertThat(keys.get(0).path("required").asBoolean()).isTrue();
        }
    }

    @Test
    void errorsAreProblemDocuments() {
        assertThat(operations()).allSatisfy(op -> assertThat(
                op.at("/responses/default/content/application~1problem+json/schema/$ref").asText())
                .as(op.path("operationId").asText()).endsWith("/Problem"));
        List<String> properties = new ArrayList<>();
        doc.at("/components/schemas/Problem/properties").fieldNames().forEachRemaining(properties::add);
        assertThat(properties).contains("type", "title", "status", "detail");
    }

    @Test
    void operatorAndSandboxPathsDoNotUseTheApiKey() {
        JsonNode admin = operation("/admin/merchants", "post").path("security");
        assertThat(admin.size()).isEqualTo(1);
        assertThat(admin.get(0).has("adminToken")).isTrue();
        assertThat(admin.get(0).size()).isEqualTo(1);
        JsonNode sandbox = operation("/sandbox/pix/{txid}/pay", "post").path("security");
        assertThat(sandbox.isArray()).isTrue();
        assertThat(sandbox.size()).isZero();
    }

    @Test
    void publicPaymentLinkPathsNeedNoCredential() {
        for (String[] op : new String[][] {{"/public/payment-links/{id}", "get"}, {"/public/payment-links/{id}/pix", "post"},
                {"/public/payment-links/{id}/card", "post"}}) {
            JsonNode security = operation(op[0], op[1]).path("security");
            assertThat(security.isArray()).as(op[0]).isTrue();
            assertThat(security.size()).as(op[0]).isZero();
        }
    }

    @Test
    void tagsAreSortedSoTheDocumentIsStable() {
        List<String> names = new ArrayList<>();
        doc.path("tags").forEach(tag -> names.add(tag.path("name").asText()));
        assertThat(names).isNotEmpty().isSorted().doesNotHaveDuplicates();
    }

    @Test
    void operatorTokenIsOnlyASecurityScheme() {
        assertThat(operation("/admin/merchants", "post").path("parameters").findValuesAsText("name"))
                .doesNotContain("X-Admin-Token");
    }

    @Test
    void blockingACardDocumentsCreatedAndAlreadyBlocked() {
        JsonNode responses = operation("/risk/blocked-cards", "post").path("responses");
        for (String status : List.of("201", "200")) {
            assertThat(responses.at("/" + status + "/content/application~1json/schema/$ref").asText()).as(status)
                    .endsWith("/BlockedCard");
        }
    }

    @Test
    void responseBodiesAreJsonExceptTheCsvExport() {
        JsonNode export = operation("/payments/export", "get");
        List<String> exportTypes = new ArrayList<>();
        export.at("/responses/200/content").fieldNames().forEachRemaining(exportTypes::add);
        assertThat(exportTypes).containsExactly("text/csv");

        List<String> mediaTypes = new ArrayList<>();
        operations().stream().filter(op -> op != export).forEach(op -> op.path("responses").fields().forEachRemaining(response -> {
            if (!response.getKey().equals("default")) {
                response.getValue().path("content").fieldNames().forEachRemaining(mediaTypes::add);
            }
        }));
        assertThat(mediaTypes).isNotEmpty().containsOnly("application/json");
    }

    static List<String> concat(List<String> a, List<String> b) {
        List<String> all = new ArrayList<>(a);
        all.addAll(b);
        return all;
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
