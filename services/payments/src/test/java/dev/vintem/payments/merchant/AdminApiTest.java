package dev.vintem.payments.merchant;

import static dev.vintem.payments.PaymentsApi.problem;
import static dev.vintem.payments.PaymentsApi.problemType;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import dev.vintem.payments.PaymentsTestBase;
import dev.vintem.payments.TestMerchants;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;

class AdminApiTest extends PaymentsTestBase {

    @Autowired
    TestRestTemplate http;

    @Autowired
    JdbcClient jdbc;

    @Test
    void createsAMerchantWithItsFirstApiKeyShownOnce() {
        UUID account = TestMerchants.ledgerAccount("LIABILITY");

        ResponseEntity<JsonNode> response = create(TestMerchants.ADMIN_TOKEN, "Livraria Norte", account);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        JsonNode body = response.getBody();
        assertThat(body.get("merchant").get("name").asText()).isEqualTo("Livraria Norte");
        assertThat(body.get("merchant").get("ledgerAccountId").asText()).isEqualTo(account.toString());
        String key = body.get("apiKey").get("key").asText();
        assertThat(key).matches("vk_test_[A-Za-z0-9]{32}");
        assertThat(body.get("apiKey").get("hint").asText()).isEqualTo(key.substring(key.length() - 4));
        String stored = jdbc.sql("SELECT row_to_json(k)::text FROM api_key k WHERE id = :id")
                .param("id", UUID.fromString(body.get("apiKey").get("id").asText()))
                .query(String.class)
                .single();
        assertThat(stored).doesNotContain(key).contains(ApiKeys.hash(key));
    }

    @Test
    void wrongOrMissingAdminTokenIsRejected() {
        UUID account = TestMerchants.ledgerAccount("LIABILITY");

        var wrong = create("not-the-token", "X", account);
        var missing = create(null, "X", account);

        assertThat(wrong.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(problemType(wrong)).isEqualTo(problem("unauthenticated"));
        assertThat(missing.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        // The admin token is not a Bearer credential, so no Bearer challenge.
        assertThat(wrong.getHeaders().containsKey(HttpHeaders.WWW_AUTHENTICATE)).isFalse();
        assertThat(missing.getHeaders().containsKey(HttpHeaders.WWW_AUTHENTICATE)).isFalse();
    }

    @Test
    void aLedgerAccountBelongsToOneMerchantOnly() {
        UUID account = TestMerchants.ledgerAccount("LIABILITY");
        create(TestMerchants.ADMIN_TOKEN, "First", account);

        var second = create(TestMerchants.ADMIN_TOKEN, "Second", account);

        assertThat(second.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(problemType(second)).isEqualTo(problem("merchant-exists"));
    }

    @Test
    void theLedgerAccountMustBeABrlLiability() {
        var asset = create(TestMerchants.ADMIN_TOKEN, "X", TestMerchants.ledgerAccount("ASSET"));
        var unknown = create(TestMerchants.ADMIN_TOKEN, "X", UUID.randomUUID());

        assertThat(problemType(asset)).isEqualTo(problem("merchant-account-invalid"));
        assertThat(problemType(unknown)).isEqualTo(problem("merchant-account-invalid"));
    }

    private ResponseEntity<JsonNode> create(String token, String name, UUID account) {
        var headers = new HttpHeaders();
        if (token != null) {
            headers.set("X-Admin-Token", token);
        }
        return http.postForEntity("/admin/merchants",
                new HttpEntity<>(Map.of("name", name, "ledgerAccountId", account.toString()), headers), JsonNode.class);
    }
}
