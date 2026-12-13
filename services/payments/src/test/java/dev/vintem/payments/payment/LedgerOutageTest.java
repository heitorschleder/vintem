package dev.vintem.payments.payment;

import static dev.vintem.payments.PaymentsApi.key;
import static dev.vintem.payments.PaymentsApi.problem;
import static dev.vintem.payments.PaymentsApi.problemType;
import static org.assertj.core.api.Assertions.assertThat;

import dev.vintem.payments.PaymentsApi;
import dev.vintem.payments.PaymentsTestBase;
import dev.vintem.payments.ledger.LedgerBalances;
import java.io.IOException;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.web.client.RestClientCustomizer;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;

@Import(LedgerOutageTest.Outage.class)
public class LedgerOutageTest extends PaymentsTestBase {

    static final UUID MERCHANT_ID = UUID.fromString(MERCHANT);
    public static final AtomicBoolean LEDGER_DOWN = new AtomicBoolean();
    /** When positive, the ledger goes down after this many more calls (see {@link #downAfter}). */
    static final AtomicInteger CALLS_LEFT = new AtomicInteger();

    /** Lets {@code calls} ledger calls through, then fails every later one until {@link #LEDGER_DOWN} is cleared. */
    public static void downAfter(int calls) {
        CALLS_LEFT.set(calls);
    }

    public static void ledgerUp() {
        CALLS_LEFT.set(0);
        LEDGER_DOWN.set(false);
    }

    /** Fails every ledger call at the connection level while {@link #LEDGER_DOWN} is set. */
    @TestConfiguration
    public static class Outage {
        @Bean
        RestClientCustomizer ledgerOutage() {
            return builder -> builder.requestInterceptor((request, body, execution) -> {
                if (CALLS_LEFT.get() > 0 && CALLS_LEFT.decrementAndGet() == 0) {
                    LEDGER_DOWN.set(true);
                }
                if (LEDGER_DOWN.get() && request.getURI().toString().startsWith(ledgerUrl())) {
                    throw new IOException("ledger down (test)");
                }
                return execution.execute(request, body);
            });
        }
    }

    @Autowired
    TestRestTemplate http;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    PendingOperationResumer resumer;

    PaymentsApi api;

    @BeforeEach
    void setUp() {
        api = new PaymentsApi(http);
    }

    @AfterEach
    void ledgerBack() {
        ledgerUp();
    }

    @Test
    void retryWithTheSameKeyFinishesThePendingCapture() {
        UUID id = api.authorize(900);
        long before = LedgerBalances.of(MERCHANT_ID);
        String key = key();

        LEDGER_DOWN.set(true);
        var down = api.post("/payments/" + id + "/capture", key, null);

        assertThat(down.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(down.getHeaders().getFirst("Retry-After")).isEqualTo("2");
        assertThat(problemType(down)).isEqualTo(problem("ledger-unavailable"));
        assertThat(operationStatus(id)).isEqualTo("PENDING");
        assertThat(api.get("/payments/" + id).getBody().get("status").asText()).isEqualTo("AUTHORIZED");

        LEDGER_DOWN.set(false);
        var retry = api.post("/payments/" + id + "/capture", key, null);

        assertThat(retry.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(retry.getBody().get("status").asText()).isEqualTo("CAPTURED");
        assertThat(operationStatus(id)).isEqualTo("SUCCEEDED");
        assertThat(LedgerBalances.of(MERCHANT_ID)).isEqualTo(before + 900);
    }

    @Test
    void resumerFinishesAPendingCaptureNobodyRetried() {
        UUID id = api.authorize(650);
        long before = LedgerBalances.of(MERCHANT_ID);
        String key = key();

        LEDGER_DOWN.set(true);
        assertThat(api.post("/payments/" + id + "/capture", key, null).getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(resumer.resumeDue(Duration.ZERO)).isZero();
        assertThat(operationStatus(id)).isEqualTo("PENDING");

        LEDGER_DOWN.set(false);
        assertThat(resumer.resumeDue(Duration.ZERO)).isGreaterThanOrEqualTo(1);

        assertThat(operationStatus(id)).isEqualTo("SUCCEEDED");
        assertThat(LedgerBalances.of(MERCHANT_ID)).isEqualTo(before + 650);
        var replay = api.post("/payments/" + id + "/capture", key, null);
        assertThat(replay.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(replay.getHeaders().getFirst("Idempotent-Replayed")).isEqualTo("true");
        assertThat(replay.getBody().get("status").asText()).isEqualTo("CAPTURED");
    }

    @Test
    void pendingRefundsReserveTheirAmount() {
        UUID id = api.captured(100);

        LEDGER_DOWN.set(true);
        for (int i = 0; i < 3; i++) {
            var pending = api.post("/payments/" + id + "/refunds", key(), Map.of("amountMinor", 30));
            assertThat(pending.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        }
        var fourth = api.post("/payments/" + id + "/refunds", key(), Map.of("amountMinor", 30));

        assertThat(fourth.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(problemType(fourth)).isEqualTo(problem("amount-exceeds-available"));

        LEDGER_DOWN.set(false);
        resumer.resumeDue(Duration.ZERO);
        assertThat(api.get("/payments/" + id).getBody().get("refundedMinor").asLong()).isEqualTo(90);
    }

    private String operationStatus(UUID paymentId) {
        return jdbc.sql("SELECT status FROM payment_operation WHERE payment_id = :id").param("id", paymentId).query(String.class).single();
    }
}
