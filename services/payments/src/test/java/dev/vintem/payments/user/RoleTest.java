package dev.vintem.payments.user;

import static dev.vintem.payments.PaymentsApi.problem;
import static dev.vintem.payments.PaymentsApi.problemType;
import static org.assertj.core.api.Assertions.assertThat;

import dev.vintem.payments.PaymentsApi;
import dev.vintem.payments.PaymentsTestBase;
import dev.vintem.payments.TestMerchants;
import dev.vintem.payments.TestUsers;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;

class RoleTest extends PaymentsTestBase {

    @Autowired
    TestRestTemplate http;

    @Autowired
    JdbcClient jdbc;

    TestMerchants.TestMerchant merchant;
    PaymentsApi viewer;
    PaymentsApi owner;

    @BeforeEach
    void setUp() {
        merchant = TestMerchants.create(http);
        viewer = new PaymentsApi(http, TestUsers.session(http, jdbc, merchant.id(), "VIEWER"));
        owner = new PaymentsApi(http, TestUsers.session(http, jdbc, merchant.id(), "OWNER"));
    }

    @Test
    void viewerReadsEverything() {
        for (String path : new String[] {"/payments", "/api-keys", "/webhook-endpoints", "/webhook-deliveries", "/team", "/merchant"}) {
            assertThat(viewer.get(path).getStatusCode()).as(path).isEqualTo(HttpStatus.OK);
        }
    }

    @Test
    void viewerCannotChangeAnything() {
        String keyId = owner.get("/api-keys").getBody().get("data").get(0).get("id").asText();
        String paymentId = new PaymentsApi(http, merchant.apiKey())
                .post("/payments/pix", PaymentsApi.key(), PaymentsApi.pixRequest(1000)).getBody().get("id").asText();

        assertForbidden(viewer.post("/payments/pix", PaymentsApi.key(), PaymentsApi.pixRequest(1000)));
        assertForbidden(viewer.post("/payments/" + paymentId + "/refund", PaymentsApi.key(), Map.of("amountMinor", 100)));
        assertForbidden(viewer.post("/api-keys", null, Map.of("label", "Mine")));
        assertForbidden(viewer.delete("/api-keys/" + keyId));
        assertForbidden(viewer.post("/webhook-endpoints", null, Map.of("url", "http://localhost:9/hook")));
        assertForbidden(viewer.post("/team/invites", null, Map.of("email", TestUsers.email(), "role", "OWNER")));
        assertThat(owner.get("/api-keys").getBody().get("data")).hasSize(1);
    }

    @Test
    void viewerCanSignOut() {
        assertThat(viewer.delete("/sessions/current").getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
    }

    @Test
    void ownerCanChangeThings() {
        assertThat(owner.post("/api-keys", null, Map.of("label", "Checkout")).getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(owner.post("/payments/pix", PaymentsApi.key(), PaymentsApi.pixRequest(1000)).getStatusCode())
                .isEqualTo(HttpStatus.CREATED);
    }

    private static void assertForbidden(ResponseEntity<com.fasterxml.jackson.databind.JsonNode> response) {
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(problemType(response)).isEqualTo(problem("forbidden"));
    }
}
