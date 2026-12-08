package dev.vintem.payments.user;

import static dev.vintem.payments.PaymentsApi.problem;
import static dev.vintem.payments.PaymentsApi.problemType;
import static org.assertj.core.api.Assertions.assertThat;

import dev.vintem.payments.MutableClock;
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

class SignInThrottleTest extends PaymentsTestBase {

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

    private String user() {
        String email = TestUsers.email();
        TestUsers.insert(jdbc, TestMerchants.create(http).id(), email, "OWNER");
        return email;
    }

    private void fail(String email, int times) {
        for (int i = 0; i < times; i++) {
            assertThat(TestUsers.signIn(http, email, "wrong password").getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        }
    }

    @Test
    void fifthFailureLocksTheAddressEvenForTheRightPassword() {
        String email = user();
        fail(email, 5);

        var locked = TestUsers.signIn(http, email, TestUsers.PASSWORD);

        assertThat(locked.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(problemType(locked)).isEqualTo(problem("too-many-attempts"));
        long retryAfter = Long.parseLong(locked.getHeaders().getFirst(HttpHeaders.RETRY_AFTER));
        assertThat(retryAfter).isBetween(1L, 900L);
    }

    @Test
    void unknownEmailLocksToo() {
        String email = TestUsers.email();
        fail(email, 5);

        assertThat(TestUsers.signIn(http, email, "wrong password").getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
    }

    @Test
    void successResetsFailures() {
        String email = user();
        fail(email, 4);
        assertThat(TestUsers.signIn(http, email, TestUsers.PASSWORD).getStatusCode()).isEqualTo(HttpStatus.CREATED);
        fail(email, 4);

        assertThat(TestUsers.signIn(http, email, TestUsers.PASSWORD).getStatusCode()).isEqualTo(HttpStatus.CREATED);
    }

    @Test
    void lockLiftsAfterLockout() {
        String email = user();
        fail(email, 5);

        clock.advance(Duration.ofMinutes(15).plusSeconds(1));

        assertThat(TestUsers.signIn(http, email, TestUsers.PASSWORD).getStatusCode()).isEqualTo(HttpStatus.CREATED);
    }
}
