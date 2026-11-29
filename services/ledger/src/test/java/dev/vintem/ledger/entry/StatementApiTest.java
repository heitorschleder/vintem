package dev.vintem.ledger.entry;

import static dev.vintem.ledger.LedgerApi.problem;
import static dev.vintem.ledger.LedgerApi.problemType;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import dev.vintem.ledger.LedgerApi;
import dev.vintem.ledger.PostgresTestBase;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class StatementApiTest extends PostgresTestBase {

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
        for (long amount : new long[] {100, 200, 300}) {
            api.postEntry(UUID.randomUUID().toString(), JournalEntryApiTest.transfer(cash, wallet, amount, "BRL"));
        }
    }

    @Test
    void pagesNewestFirstWithCursor() {
        ResponseEntity<JsonNode> first = api.get("/accounts/" + wallet + "/postings?limit=2");

        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode items = first.getBody().get("items");
        assertThat(items).hasSize(2);
        assertThat(items.get(0).get("amountMinor").asLong()).isEqualTo(300);
        assertThat(items.get(0).get("balanceAfterMinor").asLong()).isEqualTo(600);
        assertThat(items.get(0).get("direction").asText()).isEqualTo("CREDIT");
        assertThat(items.get(0).get("description").asText()).isEqualTo("test transfer");
        assertThat(items.get(0).hasNonNull("entryId")).isTrue();
        assertThat(items.get(0).hasNonNull("createdAt")).isTrue();
        assertThat(items.get(1).get("amountMinor").asLong()).isEqualTo(200);
        long cursor = first.getBody().get("nextBefore").asLong();
        assertThat(cursor).isEqualTo(items.get(1).get("seq").asLong());

        ResponseEntity<JsonNode> second = api.get("/accounts/" + wallet + "/postings?limit=2&before=" + cursor);

        JsonNode rest = second.getBody().get("items");
        assertThat(rest).hasSize(1);
        assertThat(rest.get(0).get("amountMinor").asLong()).isEqualTo(100);
        assertThat(second.getBody().get("nextBefore").isNull()).isTrue();
    }

    @Test
    void defaultsToFiftyItems() {
        ResponseEntity<JsonNode> response = api.get("/accounts/" + wallet + "/postings");

        assertThat(response.getBody().get("items")).hasSize(3);
        assertThat(response.getBody().get("nextBefore").isNull()).isTrue();
    }

    @Test
    void rejectsLimitOutsideRange() {
        for (String limit : new String[] {"0", "101", "abc"}) {
            ResponseEntity<JsonNode> response = api.get("/accounts/" + wallet + "/postings?limit=" + limit);
            assertThat(response.getStatusCode()).as(limit).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
            assertThat(problemType(response)).isEqualTo(problem("validation"));
        }
    }

    @Test
    void unknownAccountIsNotFound() {
        ResponseEntity<JsonNode> response = api.get("/accounts/" + UUID.randomUUID() + "/postings");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }
}
