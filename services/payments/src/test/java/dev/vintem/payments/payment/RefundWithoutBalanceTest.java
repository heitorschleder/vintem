package dev.vintem.payments.payment;

import static dev.vintem.payments.PaymentsApi.key;
import static dev.vintem.payments.PaymentsApi.problem;
import static dev.vintem.payments.PaymentsApi.problemType;
import static org.assertj.core.api.Assertions.assertThat;

import dev.vintem.payments.PaymentsApi;
import dev.vintem.payments.PaymentsTestBase;
import dev.vintem.payments.ledger.LedgerBalances;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;

class RefundWithoutBalanceTest extends PaymentsTestBase {

    static final UUID MERCHANT_ID = UUID.fromString(MERCHANT);
    static final UUID CASH = UUID.fromString("00000000-0000-4000-8000-000000000001");

    @Autowired
    TestRestTemplate http;

    @Autowired
    JdbcClient jdbc;

    @Test
    void refundFailsWhenTheMerchantHasNoBalanceAndCanBeRetriedLater() {
        var api = new PaymentsApi(http);
        UUID id = api.captured(300);
        long drained = LedgerBalances.of(MERCHANT_ID);
        moveMerchantBalance(drained, true); // merchant withdraws everything

        String key = key();
        var refund = api.post("/payments/" + id + "/refunds", key, Map.of("amountMinor", 300));

        assertThat(refund.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(problemType(refund)).isEqualTo(problem("insufficient-balance"));
        assertThat(jdbc.sql("SELECT status FROM payment_operation WHERE payment_id = :id AND type = 'REFUND'")
                .param("id", id).query(String.class).single()).isEqualTo("FAILED");
        assertThat(api.get("/payments/" + id).getBody().get("status").asText()).isEqualTo("CAPTURED");

        moveMerchantBalance(drained, false); // money comes back
        var retry = api.post("/payments/" + id + "/refunds", key, Map.of("amountMinor", 300));
        assertThat(retry.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(retry.getBody().get("status").asText()).isEqualTo("REFUNDED");
    }

    /** Direct ledger entry between the merchant wallet and sandbox cash. */
    private void moveMerchantBalance(long amount, boolean out) {
        var postings = List.of(
                Map.of("accountId", out ? MERCHANT_ID : CASH, "direction", "DEBIT", "amountMinor", amount, "currency", "BRL"),
                Map.of("accountId", out ? CASH : MERCHANT_ID, "direction", "CREDIT", "amountMinor", amount, "currency", "BRL"));
        var headers = new HttpHeaders();
        headers.set("Idempotency-Key", "test-" + UUID.randomUUID());
        var response = http.postForEntity(ledgerUrl() + "/journal-entries",
                new HttpEntity<>(Map.of("description", "test transfer", "postings", postings), headers), String.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
    }
}
