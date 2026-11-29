package dev.vintem.wallet.session;

import static org.assertj.core.api.Assertions.assertThat;

import dev.vintem.wallet.WalletTestBase;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

/**
 * Parallel wrong passwords for one CPF must not get more real password checks than the limit: every
 * attempt waits for the one before it on the CPF's throttle row, including the very first ones.
 */
class SignInThrottleConcurrencyTest extends WalletTestBase {

    private static final int ATTEMPTS = 40;
    private static final int MAX_FAILED = 5;

    @Test
    void concurrentWrongPasswordsOnAFreshDocumentFailAtMostMaxTimes() throws Exception {
        TestHolder holder = newHolder("Burst Holder", 0);

        assertAtMostMaxFailures(wrongPasswordsInParallel(holder.document()));
    }

    @Test
    void concurrentWrongPasswordsAfterASuccessfulSignInFailAtMostMaxTimes() throws Exception {
        TestHolder holder = newHolder("Burst After Reset Holder", 0);
        api().signIn(holder.document(), "wrong");
        assertThat(api().signIn(holder.document(), PASSWORD).getStatusCode()).isEqualTo(HttpStatus.CREATED);

        assertAtMostMaxFailures(wrongPasswordsInParallel(holder.document()));
    }

    private static void assertAtMostMaxFailures(List<Integer> statuses) {
        assertThat(statuses).allMatch(status -> status == 401 || status == 429);
        assertThat(statuses).filteredOn(status -> status == 401).hasSizeLessThanOrEqualTo(MAX_FAILED);
        assertThat(statuses).filteredOn(status -> status == 429).hasSizeGreaterThanOrEqualTo(ATTEMPTS - MAX_FAILED);
    }

    private List<Integer> wrongPasswordsInParallel(String document) throws Exception {
        var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(ATTEMPTS)) {
            List<Future<Integer>> futures = new ArrayList<>();
            for (int i = 0; i < ATTEMPTS; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return api().signIn(document, "wrong").getStatusCode().value();
                }));
            }
            start.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> future : futures) {
                statuses.add(future.get());
            }
            return statuses;
        }
    }
}
