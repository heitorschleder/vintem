package dev.vintem.payments.user;

import static org.assertj.core.api.Assertions.assertThat;

import dev.vintem.payments.MutableClock;
import dev.vintem.payments.PaymentsApi;
import dev.vintem.payments.PaymentsTestBase;
import dev.vintem.payments.TestMerchants;
import dev.vintem.payments.TestUsers;
import java.time.Duration;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;

class UserRetentionTest extends PaymentsTestBase {

    @Autowired
    TestRestTemplate http;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    MutableClock clock;

    @Autowired
    UserRetention retention;

    @AfterEach
    void resetClock() {
        clock.reset();
    }

    private long count(String sql, String value) {
        return jdbc.sql(sql).param("v", value).query(Long.class).single();
    }

    @Test
    void deletesExpiredSessionsInvitesAndIdleThrottleRows() {
        var merchant = TestMerchants.create(http);
        String token = TestUsers.session(http, jdbc, merchant.id(), "OWNER");
        var owner = new PaymentsApi(http, token);
        String invitedEmail = TestUsers.email();
        owner.post("/team/invites", null, Map.of("email", invitedEmail, "role", "VIEWER"));
        String typo = TestUsers.email();
        TestUsers.signIn(http, typo, "wrong password");

        retention.prune();
        assertThat(count("SELECT count(*) FROM user_session WHERE token_hash = :v", UserTokens.hash(token))).isOne();
        assertThat(count("SELECT count(*) FROM merchant_invite WHERE email = :v", invitedEmail)).isOne();
        assertThat(count("SELECT count(*) FROM user_sign_in_throttle WHERE email_hash = :v", UserTokens.hash(typo))).isOne();

        clock.advance(Duration.ofDays(7).plusHours(1));
        retention.prune();

        assertThat(count("SELECT count(*) FROM user_session WHERE token_hash = :v", UserTokens.hash(token))).isZero();
        assertThat(count("SELECT count(*) FROM merchant_invite WHERE email = :v", invitedEmail)).isZero();
        assertThat(count("SELECT count(*) FROM user_sign_in_throttle WHERE email_hash = :v", UserTokens.hash(typo))).isZero();
    }
}
