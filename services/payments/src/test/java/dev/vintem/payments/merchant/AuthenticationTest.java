package dev.vintem.payments.merchant;

import static dev.vintem.payments.PaymentsApi.problem;
import static dev.vintem.payments.PaymentsApi.problemType;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import dev.vintem.payments.PaymentsApi;
import dev.vintem.payments.PaymentsTestBase;
import dev.vintem.payments.TestMerchants;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;

class AuthenticationTest extends PaymentsTestBase {

    @Autowired
    TestRestTemplate http;

    @Autowired
    JdbcClient jdbc;

    @Test
    void requestsWithoutAValidKeyAreRejected() {
        String path = "/payments/" + UUID.randomUUID();

        for (String authorization : new String[] {null, "Bearer junk", "Basic dXNlcjpwdw==",
                "Bearer " + ApiKeys.generate()}) {
            ResponseEntity<JsonNode> response = get(path, authorization);

            assertThat(response.getStatusCode()).as(String.valueOf(authorization)).isEqualTo(HttpStatus.UNAUTHORIZED);
            assertThat(problemType(response)).isEqualTo(problem("unauthenticated"));
            assertThat(response.getHeaders().getFirst(HttpHeaders.WWW_AUTHENTICATE)).isEqualTo("Bearer");
        }
    }

    @Test
    void aRevokedKeyStopsWorking() {
        var merchant = TestMerchants.create(http);
        var api = new PaymentsApi(http, merchant.apiKey());
        assertThat(api.get("/payments").getStatusCode()).isEqualTo(HttpStatus.OK);

        jdbc.sql("UPDATE api_key SET revoked_at = now() WHERE merchant_id = :id").param("id", merchant.id()).update();

        assertThat(api.get("/payments").getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void sandboxAndHealthEndpointsNeedNoKey() {
        assertThat(get("/actuator/health", null).getStatusCode()).isEqualTo(HttpStatus.OK);
        var pay = http.postForEntity("/sandbox/pix/unknown-txid/pay", null, JsonNode.class);
        assertThat(problemType(pay)).isEqualTo(problem("payment-not-found"));
    }

    private ResponseEntity<JsonNode> get(String path, String authorization) {
        var headers = new HttpHeaders();
        if (authorization != null) {
            headers.set(HttpHeaders.AUTHORIZATION, authorization);
        }
        return http.exchange(path, HttpMethod.GET, new HttpEntity<>(headers), JsonNode.class);
    }
}
