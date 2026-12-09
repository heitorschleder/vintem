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
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;

class TeamApiTest extends PaymentsTestBase {

    @Autowired
    TestRestTemplate http;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    MutableClock clock;

    TestMerchants.TestMerchant merchant;
    PaymentsApi owner;

    @BeforeEach
    void setUp() {
        merchant = TestMerchants.create(http);
        owner = new PaymentsApi(http, TestUsers.session(http, jdbc, merchant.id(), "OWNER"));
    }

    @AfterEach
    void resetClock() {
        clock.reset();
    }

    private JsonNode invite(String email, String role) {
        var response = owner.post("/team/invites", null, Map.of("email", email, "role", role));
        assertThat(response.getStatusCode()).as(String.valueOf(response.getBody())).isEqualTo(HttpStatus.CREATED);
        return response.getBody();
    }

    private ResponseEntity<JsonNode> accept(String token, String name, String password) {
        return http.postForEntity("/invites/" + token + "/accept", Map.of("name", name, "password", password), JsonNode.class);
    }

    @Test
    void ownerInvitesAndTheInviteeJoins() {
        String email = TestUsers.email();
        JsonNode invite = invite(email, "VIEWER");
        String token = invite.get("token").asText();
        assertThat(token).startsWith("vi_");

        JsonNode preview = http.getForObject("/invites/" + token, JsonNode.class);
        assertThat(preview.get("merchantName").asText()).isEqualTo("Test merchant");
        assertThat(preview.get("email").asText()).isEqualTo(email);
        assertThat(preview.get("role").asText()).isEqualTo("VIEWER");

        var accepted = accept(token, "Caio Lima", "a long enough password");
        assertThat(accepted.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        JsonNode me = new PaymentsApi(http, accepted.getBody().get("token").asText()).get("/merchant").getBody();
        assertThat(me.get("user").get("name").asText()).isEqualTo("Caio Lima");
        assertThat(me.get("user").get("role").asText()).isEqualTo("VIEWER");
        assertThat(TestUsers.signIn(http, email, "a long enough password").getStatusCode()).isEqualTo(HttpStatus.CREATED);

        assertThat(http.getForEntity("/invites/" + token, JsonNode.class).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        var again = accept(token, "Caio Lima", "a long enough password");
        assertThat(problemType(again)).isEqualTo(problem("invite-not-found"));
        JsonNode team = owner.get("/team").getBody();
        assertThat(team.get("members")).hasSize(2);
        assertThat(team.get("invites")).isEmpty();
    }

    @Test
    void inviteTokenIsShownOnceAndStoredHashed() {
        String token = invite(TestUsers.email(), "OWNER").get("token").asText();

        JsonNode team = owner.get("/team").getBody();
        assertThat(team.get("invites")).hasSize(1);
        assertThat(team.toString()).doesNotContain(token).doesNotContain(UserTokens.hash(token));
        assertThat(jdbc.sql("SELECT token_hash FROM merchant_invite WHERE merchant_id = :m").param("m", merchant.id())
                .query(String.class).single()).isEqualTo(UserTokens.hash(token));
    }

    @Test
    void ownMemberRowIsMarked() {
        JsonNode members = owner.get("/team").getBody().get("members");

        assertThat(members).hasSize(1);
        assertThat(members.get(0).get("you").asBoolean()).isTrue();
    }

    @Test
    void reinvitingReplacesThePendingInvite() {
        String email = TestUsers.email();
        String first = invite(email, "VIEWER").get("token").asText();
        String second = invite(email.toUpperCase(), "OWNER").get("token").asText();

        assertThat(owner.get("/team").getBody().get("invites")).hasSize(1);
        assertThat(http.getForEntity("/invites/" + first, JsonNode.class).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(http.getForObject("/invites/" + second, JsonNode.class).get("role").asText()).isEqualTo("OWNER");
    }

    @Test
    void invitingAnExistingUserIs409() {
        String email = TestUsers.email();
        TestUsers.insert(jdbc, TestMerchants.create(http).id(), email, "OWNER");

        var response = owner.post("/team/invites", null, Map.of("email", email, "role", "VIEWER"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(problemType(response)).isEqualTo(problem("email-taken"));
    }

    @Test
    void invalidInviteRequestsAre422() {
        assertThat(owner.post("/team/invites", null, Map.of("email", "not-an-email", "role", "VIEWER")).getStatusCode())
                .isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(owner.post("/team/invites", null, Map.of("email", TestUsers.email(), "role", "ADMIN")).getStatusCode())
                .isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
    }

    @Test
    void shortPasswordIs422() {
        String token = invite(TestUsers.email(), "VIEWER").get("token").asText();

        assertThat(accept(token, "Caio", "short").getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
    }

    @Test
    void passwordOver72BytesIs422NotA500() {
        String token = invite(TestUsers.email(), "VIEWER").get("token").asText();

        var ascii = accept(token, "Caio", "x".repeat(73));
        var multibyte = accept(token, "Caio", "ç".repeat(40));

        assertThat(ascii.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(problemType(ascii)).isEqualTo(problem("validation"));
        assertThat(multibyte.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(accept(token, "Caio", "x".repeat(72)).getStatusCode()).isEqualTo(HttpStatus.CREATED);
    }

    @Test
    void expiredInviteIs404() {
        String token = invite(TestUsers.email(), "VIEWER").get("token").asText();

        clock.advance(Duration.ofDays(7).plusMinutes(1));

        assertThat(http.getForEntity("/invites/" + token, JsonNode.class).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(problemType(accept(token, "Caio", "a long enough password"))).isEqualTo(problem("invite-not-found"));
    }

    @Test
    void revokedInviteIs404() {
        JsonNode invite = invite(TestUsers.email(), "VIEWER");

        assertThat(owner.delete("/team/invites/" + invite.get("id").asText()).getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);

        assertThat(problemType(accept(invite.get("token").asText(), "Caio", "a long enough password")))
                .isEqualTo(problem("invite-not-found"));
    }

    @Test
    void malformedInviteTokenIs404() {
        assertThat(http.getForEntity("/invites/nonsense", JsonNode.class).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void removingAMemberEndsTheirSession() {
        String email = TestUsers.email();
        UUID viewerId = TestUsers.insert(jdbc, merchant.id(), email, "VIEWER");
        var viewer = new PaymentsApi(http, TestUsers.signIn(http, email, TestUsers.PASSWORD).getBody().get("token").asText());
        assertThat(viewer.get("/payments").getStatusCode()).isEqualTo(HttpStatus.OK);

        assertThat(owner.delete("/team/members/" + viewerId).getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);

        assertThat(viewer.get("/payments").getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(TestUsers.signIn(http, email, TestUsers.PASSWORD).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void lastOwnerCannotBeRemoved() {
        UUID ownerId = UUID.fromString(owner.get("/merchant").getBody().get("user").get("id").asText());

        var response = owner.delete("/team/members/" + ownerId);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(problemType(response)).isEqualTo(problem("last-owner"));
    }

    @Test
    void anOwnerCanBeRemovedWhenAnotherRemains() {
        UUID second = TestUsers.insert(jdbc, merchant.id(), TestUsers.email(), "OWNER");

        assertThat(owner.delete("/team/members/" + second).getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
    }

    @Test
    void otherMerchantsMembersAndInvitesAre404() {
        var other = TestMerchants.create(http);
        UUID otherUser = TestUsers.insert(jdbc, other.id(), TestUsers.email(), "VIEWER");
        var otherOwner = new PaymentsApi(http, TestUsers.session(http, jdbc, other.id(), "OWNER"));
        String otherInvite = otherOwner.post("/team/invites", null, Map.of("email", TestUsers.email(), "role", "VIEWER"))
                .getBody().get("id").asText();

        assertThat(problemType(owner.delete("/team/members/" + otherUser))).isEqualTo(problem("member-not-found"));
        assertThat(problemType(owner.delete("/team/invites/" + otherInvite))).isEqualTo(problem("invite-not-found"));
        assertThat(otherOwner.get("/team").getBody().get("invites")).hasSize(1);
    }

    @Test
    void anApiKeyCannotManageTheTeam() {
        var key = new PaymentsApi(http, merchant.apiKey());

        assertThat(problemType(key.get("/team"))).isEqualTo(problem("forbidden"));
        assertThat(problemType(key.post("/team/invites", null, Map.of("email", TestUsers.email(), "role", "OWNER"))))
                .isEqualTo(problem("forbidden"));
    }

    @Test
    void operatorCreatesAMerchantWithAnOwnerInvite() {
        UUID account = TestMerchants.ledgerAccount("LIABILITY");
        var headers = new HttpHeaders();
        headers.set("X-Admin-Token", TestMerchants.ADMIN_TOKEN);
        String email = TestUsers.email();

        JsonNode created = http.postForObject("/admin/merchants",
                new HttpEntity<>(Map.of("name", "Bistrô", "ledgerAccountId", account.toString(), "ownerEmail", email), headers),
                JsonNode.class);

        JsonNode invite = created.get("ownerInvite");
        assertThat(invite.get("email").asText()).isEqualTo(email);
        assertThat(invite.get("role").asText()).isEqualTo("OWNER");
        var accepted = accept(invite.get("token").asText(), "Bia", "a long enough password");
        assertThat(accepted.getBody().get("merchant").get("name").asText()).isEqualTo("Bistrô");
    }

    @Test
    void operatorCanStillCreateAMerchantWithoutOwner() {
        assertThat(TestMerchants.create(http).apiKey()).startsWith("vk_test_");
    }

    @Test
    void sampleUsersSignIn() {
        var ownerSession = TestUsers.signIn(http, "owner@padaria.example", "sandbox-owner-1");
        var viewerSession = TestUsers.signIn(http, "viewer@padaria.example", "sandbox-viewer-1");

        assertThat(ownerSession.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(ownerSession.getBody().get("user").get("role").asText()).isEqualTo("OWNER");
        assertThat(ownerSession.getBody().get("merchant").get("id").asText()).isEqualTo(SAMPLE_MERCHANT_ID.toString());
        assertThat(viewerSession.getBody().get("user").get("role").asText()).isEqualTo("VIEWER");
    }
}
