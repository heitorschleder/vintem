package dev.vintem.ledger.account;

import static dev.vintem.ledger.LedgerApi.problem;
import static dev.vintem.ledger.LedgerApi.problemType;
import static dev.vintem.ledger.LedgerApi.uniqueCode;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import dev.vintem.ledger.LedgerApi;
import dev.vintem.ledger.PostgresTestBase;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class AccountApiTest extends PostgresTestBase {

    @Autowired
    TestRestTemplate http;

    LedgerApi api;

    @BeforeEach
    void setUp() {
        api = new LedgerApi(http);
    }

    private Map<String, Object> wallet(String code, String currency) {
        return Map.of("code", code, "name", "Wallet", "type", "LIABILITY", "currency", currency);
    }

    @Test
    void createsAccountWithZeroBalance() {
        String code = uniqueCode("customer");
        ResponseEntity<JsonNode> created = api.createAccount(wallet(code, "BRL"));

        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        JsonNode body = created.getBody();
        assertThat(created.getHeaders().getLocation()).hasToString("/accounts/" + body.get("id").asText());
        assertThat(body.get("code").asText()).isEqualTo(code);
        assertThat(body.get("type").asText()).isEqualTo("LIABILITY");
        assertThat(body.get("currency").asText()).isEqualTo("BRL");
        assertThat(body.get("allowNegative").asBoolean()).isFalse();
        assertThat(body.get("balanceMinor").asLong()).isZero();

        ResponseEntity<JsonNode> fetched = api.getAccount(body.get("id").asText());
        assertThat(fetched.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(fetched.getBody()).isEqualTo(body);
    }

    @Test
    void rejectsDuplicateCode() {
        String code = uniqueCode("customer");
        api.createAccount(wallet(code, "BRL"));

        ResponseEntity<JsonNode> duplicate = api.createAccount(wallet(code, "BRL"));

        assertThat(duplicate.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(problemType(duplicate)).isEqualTo(problem("duplicate-account-code"));
    }

    @Test
    void rejectsInvalidCurrency() {
        for (String currency : new String[] {"brl", "XX", "XXY"}) {
            ResponseEntity<JsonNode> response = api.createAccount(wallet(uniqueCode("customer"), currency));
            assertThat(response.getStatusCode()).as(currency).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
            assertThat(problemType(response)).isEqualTo(problem("validation"));
        }
    }

    @Test
    void rejectsInvalidCodeAndMissingType() {
        ResponseEntity<JsonNode> badCode = api.createAccount(wallet("Has Spaces", "BRL"));
        assertThat(badCode.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);

        ResponseEntity<JsonNode> noType =
                api.createAccount(Map.of("code", uniqueCode("x"), "name", "n", "currency", "BRL"));
        assertThat(noType.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(problemType(noType)).isEqualTo(problem("validation"));
    }

    @Test
    void unknownAccountIsNotFound() {
        ResponseEntity<JsonNode> response = api.getAccount(UUID.randomUUID());

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(problemType(response)).isEqualTo(problem("account-not-found"));
    }
}
