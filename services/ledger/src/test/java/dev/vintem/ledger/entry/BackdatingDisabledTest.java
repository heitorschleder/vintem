package dev.vintem.ledger.entry;

import static dev.vintem.ledger.LedgerApi.problem;
import static dev.vintem.ledger.LedgerApi.problemType;
import static org.assertj.core.api.Assertions.assertThat;

import dev.vintem.ledger.LedgerApi;
import dev.vintem.ledger.PostgresTestBase;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;

/** Backdating is off unless the sandbox turns it on. */
class BackdatingDisabledTest extends PostgresTestBase {

    @Autowired
    TestRestTemplate http;

    @Test
    void occurredAtIsRejectedWhenBackdatingIsOff() {
        var api = new LedgerApi(http);
        UUID cash = api.createAccount("ASSET", "BRL", true);
        UUID wallet = api.createAccount("LIABILITY", "BRL", false);
        String key = UUID.randomUUID().toString();

        var response = api.postEntry(key,
                BackdatedEntryTest.backdated(cash, wallet, 100, Instant.now().minus(1, ChronoUnit.DAYS)));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(problemType(response)).isEqualTo(problem("validation"));
        assertThat(response.getBody().get("detail").asText()).contains("occurredAt");
        assertThat(api.balanceOf(wallet)).isZero();
        // The key was not used up: the same key posts normally afterwards.
        assertThat(api.postEntry(key, JournalEntryApiTest.transfer(cash, wallet, 100, "BRL")).getStatusCode())
                .isEqualTo(HttpStatus.CREATED);
    }
}
