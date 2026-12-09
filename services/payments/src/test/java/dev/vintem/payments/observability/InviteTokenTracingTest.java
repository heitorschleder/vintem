package dev.vintem.payments.observability;

import static org.assertj.core.api.Assertions.assertThat;

import dev.vintem.payments.ObservabilityTestBase;
import dev.vintem.payments.user.UserTokens;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;

/** Invite tokens are credentials: the database keeps their hash, so traces must not keep them either. */
class InviteTokenTracingTest extends ObservabilityTestBase {

    @Autowired
    TestRestTemplate http;

    @Test
    void inviteTokensAreRedactedFromServerSpans() {
        String token = UserTokens.invite();

        http.getForEntity("/invites/" + token, String.class);

        var span = awaitSpan(s -> s.getAttributes().asMap().values().stream()
                .anyMatch(v -> String.valueOf(v).contains("/invites/")));
        assertThat(span.getAttributes().asMap().values()).allSatisfy(v -> assertThat(String.valueOf(v)).doesNotContain(token));
        assertThat(span.getName()).doesNotContain(token);
    }
}
