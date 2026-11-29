package dev.vintem.payments.ledger;

import dev.vintem.payments.PaymentsTestBase;
import java.util.UUID;
import org.springframework.boot.test.web.client.TestRestTemplate;
import com.fasterxml.jackson.databind.JsonNode;

/** Reads balances straight from the in-JVM ledger. */
public final class LedgerBalances {

    private LedgerBalances() {}

    public static long of(UUID accountId) {
        return new TestRestTemplate()
                .getForObject(PaymentsTestBase.ledgerUrl() + "/accounts/" + accountId, JsonNode.class)
                .get("balanceMinor").asLong();
    }
}
