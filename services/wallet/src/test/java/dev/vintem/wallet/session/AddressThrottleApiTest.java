package dev.vintem.wallet.session;

import static dev.vintem.wallet.WalletApi.problem;
import static dev.vintem.wallet.WalletApi.problemType;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import dev.vintem.wallet.WalletTestBase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Password spraying: one address tries one password across many CPFs, so the per-CPF lockout never trips. Every
 * test request comes from 127.0.0.1, so this class gives that address a budget of three attempts.
 */
class AddressThrottleApiTest extends WalletTestBase {

    private static final int MAX_ATTEMPTS = 3;

    @DynamicPropertySource
    static void smallBudget(DynamicPropertyRegistry registry) {
        registry.add("vintem.wallet.address-throttle.max-attempts", () -> MAX_ATTEMPTS);
    }

    @BeforeEach
    void freshBudget() throws Exception {
        flushRedis();
    }

    @Test
    void fourthAttemptFromOneAddressIsRefusedAcrossDocuments() {
        for (int i = 0; i < MAX_ATTEMPTS; i++) {
            assertThat(api().signIn(randomDocument(), "summer2026").getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        }

        var refused = api().signIn(randomDocument(), "summer2026");

        assertThat(refused.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(problemType(refused)).isEqualTo(problem("too-many-attempts"));
        assertThat(refused.getBody().get("detail").asText()).contains("from this address");
        long retryAfter = Long.parseLong(refused.getHeaders().getFirst(HttpHeaders.RETRY_AFTER));
        assertThat(retryAfter).isBetween(1L, Duration.ofMinutes(15).toSeconds());
    }

    @Test
    void rightPasswordIsRefusedOnceTheAddressIsOverItsLimit() {
        TestHolder holder = newHolder("Sprayed Holder", 0);
        for (int i = 0; i < MAX_ATTEMPTS; i++) {
            api().signIn(randomDocument(), PASSWORD);
        }

        var refused = api().signIn(holder.document(), PASSWORD);

        assertThat(refused.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(sessionsOf(holder.id())).isZero();
    }

    @Test
    void parallelAttemptsFromOneAddressPassTheLimitAtMostMaxTimes() throws Exception {
        int attempts = 20;
        var start = new CountDownLatch(1);
        List<Integer> statuses = new ArrayList<>();
        try (var pool = Executors.newFixedThreadPool(attempts)) {
            List<Future<Integer>> futures = new ArrayList<>();
            for (int i = 0; i < attempts; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return api().signIn(randomDocument(), "summer2026").getStatusCode().value();
                }));
            }
            start.countDown();
            for (Future<Integer> future : futures) {
                statuses.add(future.get());
            }
        }

        assertThat(statuses).filteredOn(status -> status == 401).hasSize(MAX_ATTEMPTS);
        assertThat(statuses).filteredOn(status -> status == 429).hasSize(attempts - MAX_ATTEMPTS);
    }

    @Test
    void redisDownLetsSignInThrough() {
        TestHolder holder = newHolder("Redis Outage Holder", 0);
        for (int i = 0; i < MAX_ATTEMPTS; i++) {
            api().signIn(randomDocument(), "summer2026");
        }
        pauseRedis();
        try {
            long started = System.nanoTime();
            var response = api().signIn(holder.document(), PASSWORD);

            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
            assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(2));
        } finally {
            unpauseRedis();
        }
    }

    private long sessionsOf(UUID holderId) {
        return jdbc.sql("SELECT count(*) FROM session WHERE holder_id = :holder").param("holder", holderId)
                .query(Long.class).single();
    }

    /** A CPF-shaped number that no holder has, so each attempt is a fresh CPF for the per-CPF lockout. */
    private static String randomDocument() {
        return String.format("%011d", ThreadLocalRandom.current().nextLong(100_000_000_000L));
    }
}
