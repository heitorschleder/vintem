package dev.vintem.payments.pix;

import com.fasterxml.jackson.databind.JsonNode;
import dev.vintem.payments.PaymentsTestBase;
import dev.vintem.payments.TestMerchants;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

/** Calls the wallet-rail API the way the wallet service does, and funds payer wallets in the ledger. */
public final class WalletRail {

    static final String TOKEN = "test-wallet-rail-token";
    private static final UUID SANDBOX_CASH = UUID.fromString("00000000-0000-4000-8000-000000000001");

    private final TestRestTemplate http;
    private final String token;

    public WalletRail(TestRestTemplate http) {
        this(http, TOKEN);
    }

    WalletRail(TestRestTemplate http, String token) {
        this.http = http;
        this.token = token;
    }

    ResponseEntity<JsonNode> charge(String txid) {
        return http.exchange("/wallet-rail/pix/charges/" + txid, HttpMethod.GET, new HttpEntity<>(headers()), JsonNode.class);
    }

    public ResponseEntity<JsonNode> pay(String txid, UUID payerAccountId, String payerReference) {
        return http.postForEntity("/wallet-rail/pix/charges/" + txid + "/payments",
                new HttpEntity<>(Map.of("payerAccountId", payerAccountId.toString(), "payerReference", payerReference), headers()),
                JsonNode.class);
    }

    private HttpHeaders headers() {
        var headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (token != null) {
            headers.set("X-Wallet-Rail-Token", token);
        }
        return headers;
    }

    /** A holder's wallet in the ledger (a LIABILITY account) with {@code openingMinor} in it. */
    public static UUID fundedWallet(long openingMinor) {
        UUID account = TestMerchants.ledgerAccount("LIABILITY");
        if (openingMinor > 0) {
            var headers = new HttpHeaders();
            headers.set("Idempotency-Key", "test:deposit:" + UUID.randomUUID());
            var body = Map.of("description", "Sample opening deposit", "postings", List.of(
                    Map.of("accountId", SANDBOX_CASH, "direction", "DEBIT", "amountMinor", openingMinor, "currency", "BRL"),
                    Map.of("accountId", account, "direction", "CREDIT", "amountMinor", openingMinor, "currency", "BRL")));
            var response = new TestRestTemplate().postForEntity(PaymentsTestBase.ledgerUrl() + "/journal-entries",
                    new HttpEntity<>(body, headers), JsonNode.class);
            if (!response.getStatusCode().is2xxSuccessful()) {
                throw new IllegalStateException("deposit failed: " + response.getBody());
            }
        }
        return account;
    }

    static JsonNode ledgerEntry(UUID entryId) {
        return new TestRestTemplate().getForObject(PaymentsTestBase.ledgerUrl() + "/journal-entries/" + entryId, JsonNode.class);
    }
}
