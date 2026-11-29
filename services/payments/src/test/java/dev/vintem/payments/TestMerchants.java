package dev.vintem.payments;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.UUID;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;

/** Creates merchants the way an operator would: a ledger account first, then the admin API. */
public final class TestMerchants {

    public static final String ADMIN_TOKEN = "test-admin-token";

    public record TestMerchant(UUID id, UUID ledgerAccountId, String apiKey) {}

    private TestMerchants() {}

    /** A fresh BRL account of {@code type} in the in-JVM ledger. */
    public static UUID ledgerAccount(String type) {
        String code = "test:merchant:" + UUID.randomUUID();
        JsonNode account = new TestRestTemplate().postForObject(PaymentsTestBase.ledgerUrl() + "/accounts",
                Map.of("code", code, "name", "Test merchant wallet", "type", type, "currency", "BRL"), JsonNode.class);
        return UUID.fromString(account.get("id").asText());
    }

    public static TestMerchant create(TestRestTemplate http) {
        UUID account = ledgerAccount("LIABILITY");
        var headers = new HttpHeaders();
        headers.set("X-Admin-Token", ADMIN_TOKEN);
        JsonNode body = http.postForObject("/admin/merchants",
                new HttpEntity<>(Map.of("name", "Test merchant", "ledgerAccountId", account.toString()), headers),
                JsonNode.class);
        return new TestMerchant(UUID.fromString(body.get("merchant").get("id").asText()), account,
                body.get("apiKey").get("key").asText());
    }
}
