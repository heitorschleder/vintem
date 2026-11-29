package dev.vintem.payments.payment;

import static dev.vintem.payments.PaymentsApi.key;
import static org.assertj.core.api.Assertions.assertThat;

import dev.vintem.payments.PaymentsApi;
import dev.vintem.payments.PaymentsTestBase;
import dev.vintem.payments.ledger.LedgerBalances;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;

class PaymentConcurrencyTest extends PaymentsTestBase {

    static final UUID MERCHANT_ID = UUID.fromString(MERCHANT);

    @Autowired
    TestRestTemplate http;

    @Autowired
    JdbcClient jdbc;

    PaymentsApi api;

    @BeforeEach
    void setUp() {
        api = new PaymentsApi(http);
    }

    @Test
    void parallelRefundsNeverExceedTheCapturedAmount() throws Exception {
        UUID id = api.captured(100);
        long before = LedgerBalances.of(MERCHANT_ID);

        List<Integer> statuses = inParallel(10, () ->
                api.post("/payments/" + id + "/refunds", key(), Map.of("amountMinor", 30)).getStatusCode().value());

        assertThat(statuses).filteredOn(s -> s == 200).hasSize(3);
        assertThat(statuses).filteredOn(s -> s == 422).hasSize(7);
        assertThat(api.get("/payments/" + id).getBody().get("refundedMinor").asLong()).isEqualTo(90);
        assertThat(LedgerBalances.of(MERCHANT_ID)).isEqualTo(before - 90);
    }

    @Test
    void parallelCapturesPostOneLedgerEntry() throws Exception {
        UUID id = api.authorize(400);
        long before = LedgerBalances.of(MERCHANT_ID);

        List<Integer> statuses = inParallel(10, () ->
                api.post("/payments/" + id + "/capture", key(), null).getStatusCode().value());

        assertThat(statuses).filteredOn(s -> s == 200).hasSize(1);
        assertThat(statuses).filteredOn(s -> s == 409).hasSize(9);
        assertThat(LedgerBalances.of(MERCHANT_ID)).isEqualTo(before + 400);
        assertThat(jdbc.sql("SELECT count(*) FROM payment_operation WHERE payment_id = :id").param("id", id).query(Long.class).single())
                .isEqualTo(1);
    }

    @Test
    void sameKeyInParallelCreatesOnePayment() throws Exception {
        String key = key();
        var request = PaymentsApi.cardRequest(1200, dev.vintem.payments.card.SandboxCards.APPROVED);

        List<String> ids = inParallel(8, () -> {
            var response = api.post("/payments/card", key, request);
            return response.getStatusCode().value() + ":" + response.getBody().get("id");
        });

        assertThat(ids).allMatch(r -> r.startsWith("201:"));
        assertThat(ids.stream().distinct()).hasSize(1);
    }

    private static <T> List<T> inParallel(int threads, Callable<T> call) throws Exception {
        var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(threads)) {
            List<Future<T>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return call.call();
                }));
            }
            start.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> future : futures) {
                results.add(future.get());
            }
            return results;
        }
    }
}
