package dev.vintem.wallet.session;

import static dev.vintem.wallet.WalletApi.problem;
import static dev.vintem.wallet.WalletApi.problemType;
import static org.assertj.core.api.Assertions.assertThat;

import dev.vintem.wallet.WalletApi;
import dev.vintem.wallet.WalletTestBase;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import com.fasterxml.jackson.databind.JsonNode;

class SessionApiTest extends WalletTestBase {

    @Test
    void signInReturnsTokenThatAuthenticatesMe() {
        var response = api().signIn(ANA_DOCUMENT, PASSWORD);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        String token = response.getBody().get("token").asText();
        assertThat(token).startsWith("vw_").hasSize(3 + 43);
        assertThat(response.getBody().at("/holder/name").asText()).isEqualTo("Ana Lima");
        assertThat(response.getBody().at("/holder/id").asText()).isNotBlank();
        Instant expiresAt = Instant.parse(response.getBody().get("expiresAt").asText());
        assertThat(expiresAt).isBetween(Instant.now().plus(Duration.ofHours(11)), Instant.now().plus(Duration.ofHours(13)));

        var me = new WalletApi(http, token).get("/me");

        assertThat(me.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(me.getBody().get("name").asText()).isEqualTo("Ana Lima");
        assertThat(me.getBody().get("balanceMinor").asLong()).isEqualTo(150000);
    }

    @Test
    void tokenIsStoredOnlyAsItsHash() {
        String token = signIn(ANA_DOCUMENT);

        assertThat(jdbc.sql("SELECT count(*) FROM session WHERE token_hash = :token").param("token", token).query(Long.class).single())
                .isZero();
    }

    @Test
    void formattedDocumentSignsIn() {
        assertThat(api().signIn("529.982.247-25", PASSWORD).getStatusCode()).isEqualTo(HttpStatus.CREATED);
    }

    @Test
    void wrongPasswordAndUnknownDocumentLookTheSame() {
        var wrongPassword = api().signIn(BRUNO_DOCUMENT, "not-the-password");
        var unknown = api().signIn("00000000191", PASSWORD);

        assertThat(wrongPassword.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(unknown.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(problemType(wrongPassword)).isEqualTo(problem("invalid-credentials"));
        assertThat(wrongPassword.getBody().get("detail")).isEqualTo(unknown.getBody().get("detail"));
        assertThat(wrongPassword.getBody().get("type")).isEqualTo(unknown.getBody().get("type"));
    }

    @Test
    void missingFieldsAreValidationErrors() {
        var response = api().post("/sessions", null, java.util.Map.of("document", ANA_DOCUMENT));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(problemType(response)).isEqualTo(problem("validation"));
    }

    @Test
    void fifthFailureLocksForFifteenMinutes() {
        TestHolder holder = newHolder("Lockout Holder", 0);
        for (int i = 0; i < 5; i++) {
            assertThat(api().signIn(holder.document(), "wrong").getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        }

        var locked = api().signIn(holder.document(), PASSWORD);

        assertThat(locked.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(problemType(locked)).isEqualTo(problem("too-many-attempts"));
        assertThat(Long.parseLong(locked.getHeaders().getFirst(HttpHeaders.RETRY_AFTER))).isBetween(1L, 900L);

        clock.advance(Duration.ofMinutes(15).plusSeconds(1));

        assertThat(api().signIn(holder.document(), PASSWORD).getStatusCode()).isEqualTo(HttpStatus.CREATED);
    }

    @Test
    void unknownDocumentLocksExactlyLikeAKnownOne() {
        String unknown = String.format("%011d", Math.floorMod(java.util.UUID.randomUUID().getMostSignificantBits(), 100_000_000_000L));
        TestHolder known = newHolder("Known Holder", 0);
        for (int i = 0; i < 5; i++) {
            assertThat(api().signIn(unknown, "wrong").getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
            assertThat(api().signIn(known.document(), "wrong").getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        }

        var lockedUnknown = api().signIn(unknown, PASSWORD);
        var lockedKnown = api().signIn(known.document(), PASSWORD);

        for (var locked : java.util.List.of(lockedUnknown, lockedKnown)) {
            assertThat(locked.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
            assertThat(problemType(locked)).isEqualTo(problem("too-many-attempts"));
            assertThat(Long.parseLong(locked.getHeaders().getFirst(HttpHeaders.RETRY_AFTER))).isBetween(1L, 900L);
        }
        assertThat(lockedUnknown.getBody().get("detail")).isEqualTo(lockedKnown.getBody().get("detail"));
    }

    @Test
    void throttleStoresOnlyAHashOfTheDocument() {
        String unknown = String.format("%011d", Math.floorMod(java.util.UUID.randomUUID().getMostSignificantBits(), 100_000_000_000L));
        api().signIn(unknown, "wrong");

        assertThat(jdbc.sql("SELECT count(*) FROM sign_in_throttle WHERE document_hash LIKE :doc")
                .param("doc", "%" + unknown + "%").query(Long.class).single()).isZero();
        assertThat(jdbc.sql("SELECT count(*) FROM sign_in_throttle").query(Long.class).single()).isPositive();
    }

    @Test
    void successfulSignInResetsTheFailureCount() {
        TestHolder holder = newHolder("Reset Holder", 0);
        for (int i = 0; i < 4; i++) {
            api().signIn(holder.document(), "wrong");
        }
        assertThat(api().signIn(holder.document(), PASSWORD).getStatusCode()).isEqualTo(HttpStatus.CREATED);
        for (int i = 0; i < 4; i++) {
            api().signIn(holder.document(), "wrong");
        }

        assertThat(api().signIn(holder.document(), PASSWORD).getStatusCode()).isEqualTo(HttpStatus.CREATED);
    }

    @Test
    void expiredTokenIsRejected() {
        WalletApi ana = as(ANA_DOCUMENT);
        assertThat(ana.get("/me").getStatusCode()).isEqualTo(HttpStatus.OK);

        clock.advance(Duration.ofHours(12).plusSeconds(1));

        var expired = ana.get("/me");
        assertThat(expired.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(problemType(expired)).isEqualTo(problem("unauthenticated"));
    }

    @Test
    void signOutRevokesToken() {
        WalletApi ana = as(ANA_DOCUMENT);

        assertThat(ana.delete("/sessions/current").getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);

        assertThat(ana.get("/me").getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(ana.delete("/sessions/current").getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void missingOrGarbageBearerIs401() {
        assertThat(api().get("/me").getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        var garbage = new WalletApi(http, "vw_garbage").get("/me");
        assertThat(garbage.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(garbage.getHeaders().getFirst(HttpHeaders.WWW_AUTHENTICATE)).isEqualTo("Bearer");
        assertThat(problemType(garbage)).isEqualTo(problem("unauthenticated"));
        var headers = new HttpHeaders();
        headers.set(HttpHeaders.AUTHORIZATION, "Basic abc");
        assertThat(http.exchange("/me", HttpMethod.GET, new HttpEntity<>(headers), JsonNode.class).getStatusCode())
                .isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void healthNeedsNoSession() {
        assertThat(api().get("/actuator/health").getStatusCode()).isEqualTo(HttpStatus.OK);
    }
}
