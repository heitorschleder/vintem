package dev.vintem.ledger.entry;

import static dev.vintem.ledger.LedgerApi.problem;
import static dev.vintem.ledger.LedgerApi.problemType;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import dev.vintem.ledger.LedgerApi;
import dev.vintem.ledger.PostgresTestBase;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.TestPropertySource;

/** Sandbox-only backdated entries: occurredAt becomes the entry's date (ADR 0024). */
@TestPropertySource(properties = "vintem.ledger.backdated-entries=true")
class BackdatedEntryTest extends PostgresTestBase {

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

    static Map<String, Object> backdated(UUID debit, UUID credit, long amount, Instant occurredAt) {
        var body = new HashMap<>(JournalEntryApiTest.transfer(debit, credit, amount, "BRL"));
        body.put("occurredAt", occurredAt.toString());
        return body;
    }

    @Test
    void backdatedEntryTakesOccurredAtAsItsDate() {
        Instant occurredAt = Instant.now().minus(40, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);

        ResponseEntity<JsonNode> created = api.postEntry(UUID.randomUUID().toString(), backdated(cash, wallet, 500, occurredAt));

        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(Instant.parse(created.getBody().get("createdAt").asText())).isEqualTo(occurredAt);
        JsonNode line = api.get("/accounts/" + wallet + "/postings").getBody().get("items").get(0);
        assertThat(Instant.parse(line.get("createdAt").asText())).isEqualTo(occurredAt);
        assertThat(api.balanceOf(wallet)).isEqualTo(500);
    }

    @Test
    void replayWithSameOccurredAtReturnsSameEntry() {
        Instant occurredAt = Instant.now().minus(3, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
        String key = UUID.randomUUID().toString();

        var first = api.postEntry(key, backdated(cash, wallet, 700, occurredAt));
        var replay = api.postEntry(key, backdated(cash, wallet, 700, occurredAt));
        var otherDate = api.postEntry(key, backdated(cash, wallet, 700, occurredAt.minusSeconds(60)));

        assertThat(replay.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(replay.getBody().get("id")).isEqualTo(first.getBody().get("id"));
        assertThat(otherDate.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(api.balanceOf(wallet)).isEqualTo(700);
    }

    @Test
    void futureOccurredAtIsRejected() {
        var response = api.postEntry(UUID.randomUUID().toString(),
                backdated(cash, wallet, 100, Instant.now().plus(1, ChronoUnit.HOURS)));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(problemType(response)).isEqualTo(problem("validation"));
        assertThat(api.balanceOf(wallet)).isZero();
    }
}
