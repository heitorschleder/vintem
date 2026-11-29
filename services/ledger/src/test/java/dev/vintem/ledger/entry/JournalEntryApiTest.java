package dev.vintem.ledger.entry;

import static dev.vintem.ledger.LedgerApi.problem;
import static dev.vintem.ledger.LedgerApi.problemType;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import dev.vintem.ledger.LedgerApi;
import dev.vintem.ledger.PostgresTestBase;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class JournalEntryApiTest extends PostgresTestBase {

    @Autowired
    TestRestTemplate http;

    LedgerApi api;
    UUID cash;
    UUID wallet;

    @BeforeEach
    void setUp() {
        api = new LedgerApi(http);
        cash = api.createAccount("ASSET", "BRL", true);
        wallet = api.createAccount("LIABILITY", "BRL", false);
    }

    static Map<String, Object> transfer(UUID debit, UUID credit, long amount, String currency) {
        return Map.of(
                "description", "test transfer",
                "postings", List.of(
                        Map.of("accountId", debit, "direction", "DEBIT", "amountMinor", amount, "currency", currency),
                        Map.of("accountId", credit, "direction", "CREDIT", "amountMinor", amount, "currency", currency)));
    }

    static String key() {
        return UUID.randomUUID().toString();
    }

    @Test
    void requiresIdempotencyKey() {
        ResponseEntity<JsonNode> response = api.postEntry(null, transfer(cash, wallet, 1000, "BRL"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(problemType(response)).isEqualTo(problem("validation"));
        assertThat(api.balanceOf(wallet)).isZero();
    }

    @Test
    void rejectsOverlongIdempotencyKey() {
        ResponseEntity<JsonNode> response = api.postEntry("k".repeat(256), transfer(cash, wallet, 1000, "BRL"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(problemType(response)).isEqualTo(problem("validation"));
        assertThat(api.balanceOf(wallet)).isZero();
    }

    @Test
    void postsBalancedEntryAndMovesBalances() {
        ResponseEntity<JsonNode> response = api.postEntry(key(), transfer(cash, wallet, 1000, "BRL"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        JsonNode entry = response.getBody();
        assertThat(response.getHeaders().getLocation()).hasToString("/journal-entries/" + entry.get("id").asText());
        assertThat(entry.get("postings")).hasSize(2);
        assertThat(entry.get("postings").get(1).get("balanceAfterMinor").asLong()).isEqualTo(1000);
        // A debit grows an asset; a credit grows a liability.
        assertThat(api.balanceOf(cash)).isEqualTo(1000);
        assertThat(api.balanceOf(wallet)).isEqualTo(1000);

        ResponseEntity<JsonNode> fetched = api.get("/journal-entries/" + entry.get("id").asText());
        assertThat(fetched.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(fetched.getBody()).isEqualTo(entry);
    }

    @Test
    void replayWithSameKeyAndBodyReturnsOriginalEntryOnce() {
        String key = key();
        ResponseEntity<JsonNode> first = api.postEntry(key, transfer(cash, wallet, 1000, "BRL"));
        ResponseEntity<JsonNode> replay = api.postEntry(key, transfer(cash, wallet, 1000, "BRL"));

        assertThat(replay.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(replay.getHeaders().getFirst("Idempotent-Replayed")).isEqualTo("true");
        assertThat(replay.getBody()).isEqualTo(first.getBody());
        assertThat(api.balanceOf(wallet)).isEqualTo(1000);
    }

    @Test
    void sameKeyWithDifferentBodyIsConflict() {
        String key = key();
        api.postEntry(key, transfer(cash, wallet, 1000, "BRL"));

        ResponseEntity<JsonNode> conflict = api.postEntry(key, transfer(cash, wallet, 999, "BRL"));

        assertThat(conflict.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(problemType(conflict)).isEqualTo(problem("idempotency-conflict"));
        assertThat(api.balanceOf(wallet)).isEqualTo(1000);
    }

    @Test
    void rejectsCurrencyThatDiffersFromAccount() {
        UUID usdCash = api.createAccount("ASSET", "USD", true);
        UUID usdOther = api.createAccount("ASSET", "USD", true);
        ResponseEntity<JsonNode> response = api.postEntry(key(), Map.of(
                "description", "mixed",
                "postings", List.of(
                        Map.of("accountId", usdCash, "direction", "DEBIT", "amountMinor", 5, "currency", "USD"),
                        Map.of("accountId", usdOther, "direction", "CREDIT", "amountMinor", 5, "currency", "USD"),
                        Map.of("accountId", cash, "direction", "DEBIT", "amountMinor", 5, "currency", "USD"),
                        Map.of("accountId", wallet, "direction", "CREDIT", "amountMinor", 5, "currency", "USD"))));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(problemType(response)).isEqualTo(problem("currency-mismatch"));
        assertThat(api.balanceOf(usdCash)).isZero();
        assertThat(api.balanceOf(cash)).isZero();
    }

    @Test
    void rejectsOverdraftAndWritesNothing() {
        UUID merchant = api.createAccount("LIABILITY", "BRL", false);
        api.postEntry(key(), transfer(cash, wallet, 500, "BRL"));

        ResponseEntity<JsonNode> response = api.postEntry(key(), transfer(wallet, merchant, 501, "BRL"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(problemType(response)).isEqualTo(problem("insufficient-balance"));
        assertThat(api.balanceOf(wallet)).isEqualTo(500);
        assertThat(api.balanceOf(merchant)).isZero();
    }

    @Test
    void failedEntryDoesNotBurnItsIdempotencyKey() {
        UUID merchant = api.createAccount("LIABILITY", "BRL", false);
        String key = key();
        assertThat(api.postEntry(key, transfer(wallet, merchant, 100, "BRL")).getStatusCode())
                .isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);

        api.postEntry(key(), transfer(cash, wallet, 100, "BRL"));

        assertThat(api.postEntry(key, transfer(wallet, merchant, 100, "BRL")).getStatusCode())
                .isEqualTo(HttpStatus.CREATED);
    }

    @Test
    void rejectsUnknownAccount() {
        ResponseEntity<JsonNode> response = api.postEntry(key(), transfer(cash, UUID.randomUUID(), 10, "BRL"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(problemType(response)).isEqualTo(problem("account-not-found"));
        assertThat(api.balanceOf(cash)).isZero();
    }

    @Test
    void rejectsUnbalancedAndMalformedEntries() {
        ResponseEntity<JsonNode> unbalanced = api.postEntry(key(), Map.of(
                "description", "bad",
                "postings", List.of(
                        Map.of("accountId", cash, "direction", "DEBIT", "amountMinor", 10, "currency", "BRL"),
                        Map.of("accountId", wallet, "direction", "CREDIT", "amountMinor", 9, "currency", "BRL"))));
        assertThat(problemType(unbalanced)).isEqualTo(problem("unbalanced-entry"));

        ResponseEntity<JsonNode> noPostings = api.postEntry(key(), Map.of("description", "empty", "postings", List.of()));
        assertThat(noPostings.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);

        ResponseEntity<JsonNode> badDirection = api.postEntry(key(), Map.of(
                "description", "bad",
                "postings", List.of(Map.of("accountId", cash, "direction", "SIDEWAYS", "amountMinor", 1, "currency", "BRL"))));
        assertThat(badDirection.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);

        assertThat(api.balanceOf(cash)).isZero();
    }

    @Test
    void rejectsFractionalOrTextAmountsInsteadOfTruncating() {
        for (Object amount : new Object[] {10.5, "150"}) {
            ResponseEntity<JsonNode> response = api.postEntry(key(), Map.of(
                    "description", "fraction",
                    "postings", List.of(
                            Map.of("accountId", cash, "direction", "DEBIT", "amountMinor", amount, "currency", "BRL"),
                            Map.of("accountId", wallet, "direction", "CREDIT", "amountMinor", amount, "currency", "BRL"))));

            assertThat(response.getStatusCode()).as("%s", amount).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
            assertThat(problemType(response)).isEqualTo(problem("validation"));
        }
        assertThat(api.balanceOf(wallet)).isZero();
    }

    @Test
    void unknownEntryIsNotFound() {
        assertThat(api.get("/journal-entries/" + UUID.randomUUID()).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }
}
