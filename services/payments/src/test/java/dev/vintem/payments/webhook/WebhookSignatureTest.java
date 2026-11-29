package dev.vintem.payments.webhook;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class WebhookSignatureTest {

    static final String SECRET = "whsec_MfKQ9r8GKYqrTwjUPD8ILPZIo2LaLaSw";
    static final String ID = "msg_p5jXN8AQM9LWM0D4loKWxJek";
    static final long TIMESTAMP = 1614265330;
    static final String BODY = "{\"test\": 2432232314}";

    @Test
    void matchesTheStandardWebhooksReferenceVector() {
        assertThat(WebhookSignature.sign(SECRET, ID, TIMESTAMP, BODY))
                .isEqualTo("v1,g0hM9SsE+OTPJTGt/tmIKtSyZlE3uFJELVlNIOLJ1OE=");
    }

    @Test
    void verifyAcceptsAFreshSignatureAndRejectsTampering() {
        Instant now = Instant.ofEpochSecond(TIMESTAMP).plusSeconds(30);
        String signature = WebhookSignature.sign(SECRET, ID, TIMESTAMP, BODY);
        String ts = Long.toString(TIMESTAMP);

        assertThat(WebhookSignature.verify(SECRET, ID, ts, signature, BODY, now)).isTrue();
        assertThat(WebhookSignature.verify(SECRET, ID, ts, "v1,bogus " + signature, BODY, now)).isTrue();
        assertThat(WebhookSignature.verify(SECRET, ID, ts, signature, BODY + " ", now)).isFalse();
        assertThat(WebhookSignature.verify(WebhookSignature.newSecret(), ID, ts, signature, BODY, now)).isFalse();
        assertThat(WebhookSignature.verify(SECRET, "msg_other", ts, signature, BODY, now)).isFalse();
        assertThat(WebhookSignature.verify(SECRET, ID, ts, signature, BODY, now.plus(Duration.ofMinutes(6)))).isFalse();
        assertThat(WebhookSignature.verify(SECRET, ID, "not-a-number", signature, BODY, now)).isFalse();
    }

    @Test
    void newSecretsHaveThePrefixAnd24RandomBytes() {
        String secret = WebhookSignature.newSecret();

        assertThat(secret).startsWith("whsec_");
        assertThat(java.util.Base64.getDecoder().decode(secret.substring(6))).hasSize(24);
        assertThat(WebhookSignature.newSecret()).isNotEqualTo(secret);
    }
}
