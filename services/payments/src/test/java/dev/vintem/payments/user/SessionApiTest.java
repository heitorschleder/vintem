package dev.vintem.payments.user;

import static dev.vintem.payments.PaymentsApi.problem;
import static dev.vintem.payments.PaymentsApi.problemType;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import dev.vintem.payments.MutableClock;
import dev.vintem.payments.PaymentsApi;
import dev.vintem.payments.PaymentsTestBase;
import dev.vintem.payments.TestMerchants;
import dev.vintem.payments.TestUsers;
import java.time.Duration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;

class SessionApiTest extends PaymentsTestBase {

    @Autowired
    TestRestTemplate http;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    MutableClock clock;

    @AfterEach
    void resetClock() {
        clock.reset();
    }

    @Test
    void signInReturnsASessionThatActsForTheMerchant() {
        var merchant = TestMerchants.create(http);
        String email = TestUsers.email();
        TestUsers.insert(jdbc, merchant.id(), email, "OWNER");

        var response = TestUsers.signIn(http, email, TestUsers.PASSWORD);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        JsonNode body = response.getBody();
        String token = body.get("token").asText();
        assertThat(token).startsWith("vs_");
        assertThat(body.get("user").get("email").asText()).isEqualTo(email);
        assertThat(body.get("user").get("role").asText()).isEqualTo("OWNER");
        assertThat(body.get("merchant").get("name").asText()).isEqualTo("Test merchant");
        assertThat(body.has("expiresAt")).isTrue();

        var api = new PaymentsApi(http, token);
        JsonNode me = api.get("/merchant").getBody();
        assertThat(me.get("id").asText()).isEqualTo(merchant.id().toString());
        assertThat(me.get("apiKeyId").isNull()).isTrue();
        assertThat(me.get("user").get("role").asText()).isEqualTo("OWNER");
        assertThat(api.get("/payments").getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(jdbc.sql("SELECT count(*) FROM user_session WHERE token_hash = :t").param("t", token)
                .query(Long.class).single()).isZero();
    }

    @Test
    void anApiKeySessionHasNoUser() {
        JsonNode me = new PaymentsApi(http).get("/merchant").getBody();

        assertThat(me.get("user").isNull()).isTrue();
        assertThat(me.get("apiKeyId").isNull()).isFalse();
    }

    @Test
    void emailIsNormalized() {
        var merchant = TestMerchants.create(http);
        String email = TestUsers.email();
        TestUsers.insert(jdbc, merchant.id(), email, "VIEWER");

        var response = TestUsers.signIn(http, "  " + email.toUpperCase() + " ", TestUsers.PASSWORD);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
    }

    @Test
    void wrongPasswordAndUnknownEmailAreTheSame401() {
        var merchant = TestMerchants.create(http);
        String email = TestUsers.email();
        TestUsers.insert(jdbc, merchant.id(), email, "OWNER");

        var wrong = TestUsers.signIn(http, email, "not the password");
        var unknown = TestUsers.signIn(http, TestUsers.email(), TestUsers.PASSWORD);

        for (var response : new Object[] {wrong, unknown}) {
            var r = (org.springframework.http.ResponseEntity<JsonNode>) response;
            assertThat(r.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
            assertThat(problemType(r)).isEqualTo(problem("invalid-credentials"));
        }
        assertThat(wrong.getBody().get("detail")).isEqualTo(unknown.getBody().get("detail"));
    }

    @Test
    void blankFieldsAre422() {
        var response = TestUsers.signIn(http, " ", "");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
    }

    @Test
    void signOutEndsTheSession() {
        var merchant = TestMerchants.create(http);
        var api = new PaymentsApi(http, TestUsers.session(http, jdbc, merchant.id(), "OWNER"));

        assertThat(api.delete("/sessions/current").getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);

        var after = api.get("/payments");
        assertThat(after.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(problemType(after)).isEqualTo(problem("unauthenticated"));
        assertThat(after.getHeaders().getFirst(HttpHeaders.WWW_AUTHENTICATE)).isEqualTo("Bearer");
    }

    @Test
    void expiredSessionIs401() {
        var merchant = TestMerchants.create(http);
        var api = new PaymentsApi(http, TestUsers.session(http, jdbc, merchant.id(), "OWNER"));

        clock.advance(Duration.ofHours(8).plusMinutes(1));

        assertThat(api.get("/payments").getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void unknownSessionTokenIs401() {
        var api = new PaymentsApi(http, UserTokens.session());

        assertThat(api.get("/payments").getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void anApiKeyCannotSignOut() {
        var response = new PaymentsApi(http).delete("/sessions/current");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(problemType(response)).isEqualTo(problem("forbidden"));
    }
}
