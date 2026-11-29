package dev.vintem.wallet.pix;

import static dev.vintem.wallet.WalletApi.key;
import static dev.vintem.wallet.WalletApi.problem;
import static dev.vintem.wallet.WalletApi.problemType;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import dev.vintem.wallet.WalletApi;
import dev.vintem.wallet.WalletTestBase;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class TransferApiTest extends WalletTestBase {

    TestHolder sender;
    TestHolder recipient;
    WalletApi api;

    @BeforeEach
    void holders() {
        sender = newHolder("Carla Mendes", 100_000);
        recipient = newHolder("Diego Rocha", 0);
        api = as(sender);
    }

    @Test
    void transferMovesMoneyBetweenWallets() {
        var response = api.post("/pix/transfers", key(), Map.of("key", recipient.email(), "amountMinor", 2_550, "description", "Lunch"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        JsonNode body = response.getBody();
        assertThat(body.get("status").asText()).isEqualTo("COMPLETED");
        assertThat(body.get("amountMinor").asLong()).isEqualTo(2_550);
        assertThat(body.get("currency").asText()).isEqualTo("BRL");
        assertThat(body.get("description").asText()).isEqualTo("Lunch");
        assertThat(body.at("/recipient/name").asText()).isEqualTo("Diego Rocha");
        assertThat(body.at("/recipient/key").asText()).isEqualTo(recipient.email());
        assertThat(body.at("/recipient/maskedDocument").asText()).matches("\\*\\*\\*\\.\\d{3}\\.\\d{3}-\\*\\*");
        assertThat(body.get("createdAt").asText()).isNotBlank();
        assertThat(body.get("completedAt").asText()).isNotBlank();
        assertThat(ledgerBalance(sender.ledgerAccountId())).isEqualTo(97_450);
        assertThat(ledgerBalance(recipient.ledgerAccountId())).isEqualTo(2_550);
        assertThat(api.balance()).isEqualTo(97_450);
        assertThat(as(recipient).balance()).isEqualTo(2_550);

        var fetched = api.get("/pix/transfers/" + body.get("id").asText());
        assertThat(fetched.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(fetched.getBody()).isEqualTo(body);
    }

    @Test
    void descriptionIsOptional() {
        var response = api.transfer(key(), recipient.randomKey(), 100);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(response.getBody().get("description").isNull()).isTrue();
    }

    @Test
    void replaySameKeyAndBodyReturnsTheSameTransfer() {
        String key = key();
        var first = api.transfer(key, recipient.email(), 1_000);
        var second = api.transfer(key, recipient.email(), 1_000);

        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(second.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(second.getHeaders().getFirst("Idempotent-Replayed")).isEqualTo("true");
        assertThat(second.getBody().get("id")).isEqualTo(first.getBody().get("id"));
        assertThat(ledgerBalance(sender.ledgerAccountId())).isEqualTo(99_000);
        assertThat(ledgerBalance(recipient.ledgerAccountId())).isEqualTo(1_000);
    }

    @Test
    void sameKeyWithADifferentAmountIs409() {
        String key = key();
        api.transfer(key, recipient.email(), 1_000);

        var conflict = api.transfer(key, recipient.email(), 2_000);

        assertThat(conflict.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(problemType(conflict)).isEqualTo(problem("idempotency-conflict"));
        assertThat(ledgerBalance(sender.ledgerAccountId())).isEqualTo(99_000);
    }

    @Test
    void idempotencyKeysBelongToOneHolder() {
        String key = key();
        TestHolder other = newHolder("Elisa Prado", 5_000);
        api.transfer(key, recipient.email(), 1_000);

        var response = as(other).transfer(key, recipient.email(), 1_000);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(ledgerBalance(recipient.ledgerAccountId())).isEqualTo(2_000);
    }

    @Test
    void missingOrLongIdempotencyKeyIs400() {
        var missing = api.transfer(null, recipient.email(), 100);
        var tooLong = api.transfer("k".repeat(256), recipient.email(), 100);

        assertThat(missing.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(problemType(missing)).isEqualTo(problem("validation"));
        assertThat(tooLong.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void transferToYourOwnKeyIs422() {
        var response = api.transfer(key(), sender.email(), 100);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(problemType(response)).isEqualTo(problem("self-transfer"));
    }

    @Test
    void unknownKeyIs404() {
        var response = api.transfer(key(), "nobody@example.com", 100);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(problemType(response)).isEqualTo(problem("pix-key-not-found"));
    }

    @Test
    void zeroAmountIsAValidationError() {
        var response = api.transfer(key(), recipient.email(), 0);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(problemType(response)).isEqualTo(problem("validation"));
    }

    @Test
    void fractionalAmountIsAValidationError() {
        var response = api.post("/pix/transfers", key(), Map.of("key", recipient.email(), "amountMinor", 10.5));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
    }

    @Test
    void amountAboveThePerPixLimitIs422() {
        deposit(sender.ledgerAccountId(), 500_000);

        var over = api.transfer(key(), recipient.email(), 500_001);
        var atLimit = api.transfer(key(), recipient.email(), 500_000);

        assertThat(over.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(problemType(over)).isEqualTo(problem("limit-exceeded"));
        assertThat(over.getBody().get("maxAmountMinor").asLong()).isEqualTo(500_000);
        assertThat(atLimit.getStatusCode()).isEqualTo(HttpStatus.CREATED);
    }

    @Test
    void ledgerRejectionIsADefinite422AndFailsTheTransfer() {
        // A holder whose wallet account the ledger does not know: the ledger refuses the entry with a 4xx.
        UUID orphan = UUID.randomUUID();
        jdbc.sql("INSERT INTO holder (id, name, document, ledger_account_id, password_hash) VALUES (:id, 'Orphan Holder', :doc, :account, 'x')")
                .param("id", orphan).param("doc", String.format("%011d", Math.floorMod(orphan.getMostSignificantBits(), 100_000_000_000L)))
                .param("account", UUID.randomUUID()).update();
        String orphanKey = "orphan-" + orphan + "@example.com";
        addKey(orphanKey, "EMAIL", orphan);
        String key = key();

        var response = api.transfer(key, orphanKey, 1_000);
        var retry = api.transfer(key, orphanKey, 1_000);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(problemType(response)).isEqualTo(problem("transfer-rejected"));
        assertThat(retry.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(jdbc.sql("SELECT DISTINCT status || ':' || failure_reason FROM pix_transfer WHERE holder_id = :h")
                .param("h", sender.id()).query(String.class).list()).containsExactly("FAILED:ledger-rejected");
        assertThat(ledgerBalance(sender.ledgerAccountId())).isEqualTo(100_000);
    }

    @Test
    void descriptionLongerThan140CharactersIs422() {
        Map<String, Object> body = new HashMap<>(Map.of("key", recipient.email(), "amountMinor", 100));
        body.put("description", "x".repeat(141));

        var response = api.post("/pix/transfers", key(), body);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(problemType(response)).isEqualTo(problem("validation"));
    }

    @Test
    void insufficientBalanceIs422AndReleasesTheKey() {
        String key = key();

        var refused = api.transfer(key, recipient.email(), 150_000);

        assertThat(refused.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(problemType(refused)).isEqualTo(problem("insufficient-balance"));
        assertThat(ledgerBalance(sender.ledgerAccountId())).isEqualTo(100_000);
        assertThat(jdbc.sql("SELECT status FROM pix_transfer WHERE holder_id = :h").param("h", sender.id()).query(String.class).single())
                .isEqualTo("FAILED");

        deposit(sender.ledgerAccountId(), 50_000);
        var retry = api.transfer(key, recipient.email(), 150_000);

        assertThat(retry.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(retry.getBody().get("status").asText()).isEqualTo("COMPLETED");
        assertThat(ledgerBalance(sender.ledgerAccountId())).isZero();
    }

    @Test
    void ledgerEntryUsesTheTransferKey() {
        UUID id = UUID.fromString(api.transfer(key(), recipient.email(), 700).getBody().get("id").asText());

        UUID entryId = jdbc.sql("SELECT ledger_entry_id FROM pix_transfer WHERE id = :id").param("id", id).query(UUID.class).single();
        JsonNode entry = new org.springframework.boot.test.web.client.TestRestTemplate()
                .getForObject(ledgerUrl() + "/journal-entries/" + entryId, JsonNode.class);
        assertThat(entry.get("description").asText()).isEqualTo("Pix transfer");
    }

    @Test
    void anotherHoldersTransferIs404() {
        String id = api.transfer(key(), recipient.email(), 100).getBody().get("id").asText();

        var response = as(recipient).get("/pix/transfers/" + id);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(problemType(response)).isEqualTo(problem("transfer-not-found"));
        assertThat(api.get("/pix/transfers/" + UUID.randomUUID()).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }
}
