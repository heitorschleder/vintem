package dev.vintem.wallet.statement;

import static dev.vintem.wallet.WalletApi.key;
import static dev.vintem.wallet.WalletApi.problem;
import static dev.vintem.wallet.WalletApi.problemType;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import dev.vintem.pix.BrCode;
import dev.vintem.wallet.StubPayments;
import dev.vintem.wallet.WalletApi;
import dev.vintem.wallet.WalletTestBase;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class StatementApiTest extends WalletTestBase {

    TestHolder sender;
    TestHolder recipient;
    WalletApi api;

    @BeforeEach
    void holders() {
        sender = newHolder("Marina Costa", 100_000);
        recipient = newHolder("Nelson Prado", 0);
        api = as(sender);
    }

    @Test
    void sentPixNamesTheRecipient() {
        String transferId = api.transfer(key(), recipient.email(), 1_000).getBody().get("id").asText();

        JsonNode statement = api.get("/me/statement").getBody();

        JsonNode line = statement.get("items").get(0);
        assertThat(line.get("kind").asText()).isEqualTo("PIX_SENT");
        assertThat(line.get("title").asText()).isEqualTo("Pix sent");
        assertThat(line.get("counterpartyName").asText()).isEqualTo("Nelson Prado");
        assertThat(line.get("direction").asText()).isEqualTo("OUT");
        assertThat(line.get("amountMinor").asLong()).isEqualTo(1_000);
        assertThat(line.get("balanceAfterMinor").asLong()).isEqualTo(99_000);
        assertThat(line.get("seq").asLong()).isPositive();
        assertThat(line.get("createdAt").asText()).isNotBlank();
        assertThat(line.get("entryId").asText()).isEqualTo(jdbc.sql("SELECT ledger_entry_id::text FROM pix_transfer WHERE id = :id::uuid")
                .param("id", transferId).query(String.class).single());
        assertThat(statement.get("nextBefore").isNull()).isTrue();
    }

    @Test
    void receivedPixNamesTheSender() {
        api.transfer(key(), recipient.randomKey(), 2_500);

        JsonNode line = as(recipient).get("/me/statement").getBody().get("items").get(0);

        assertThat(line.get("kind").asText()).isEqualTo("PIX_RECEIVED");
        assertThat(line.get("title").asText()).isEqualTo("Pix received");
        assertThat(line.get("counterpartyName").asText()).isEqualTo("Marina Costa");
        assertThat(line.get("direction").asText()).isEqualTo("IN");
        assertThat(line.get("amountMinor").asLong()).isEqualTo(2_500);
        assertThat(line.get("balanceAfterMinor").asLong()).isEqualTo(2_500);
    }

    @Test
    void refundFromAMerchantIsAnIncomingLineTitledByPayments() {
        var charge = PAYMENTS.charge("Padaria Central (sample)", 4_000);
        api.post("/pix/charge-payments", key(), Map.of("copyPaste", BrCode.payload(
                "7d9f0335-8dcc-4054-9bf9-0dbd61d36906", "VINTEM SANDBOX", "SAO PAULO", 4_000, StubPayments.txid(charge))));
        PAYMENTS.refund(charge, 1_500);
        PAYMENTS.refund(charge, 2_500);

        JsonNode items = api.get("/me/statement").getBody().get("items");

        for (int i = 0; i < 2; i++) {
            JsonNode line = items.get(i);
            assertThat(line.get("kind").asText()).isEqualTo("OTHER");
            assertThat(line.get("title").asText()).isEqualTo("Refund from Padaria Central (sample)");
            assertThat(line.get("direction").asText()).isEqualTo("IN");
        }
        assertThat(items.get(0).get("amountMinor").asLong()).isEqualTo(2_500);
        assertThat(items.get(0).get("balanceAfterMinor").asLong()).isEqualTo(100_000);
        assertThat(items.get(1).get("amountMinor").asLong()).isEqualTo(1_500);
        assertThat(api.balance()).isEqualTo(100_000);
    }

    @Test
    void chargePaymentNamesTheMerchant() {
        var charge = PAYMENTS.charge("Padaria Central (sample)", 1_500);
        api.post("/pix/charge-payments", key(), Map.of("copyPaste", BrCode.payload(
                "7d9f0335-8dcc-4054-9bf9-0dbd61d36906", "VINTEM SANDBOX", "SAO PAULO", 1_500, StubPayments.txid(charge))));

        JsonNode line = api.get("/me/statement").getBody().get("items").get(0);

        assertThat(line.get("kind").asText()).isEqualTo("CHARGE_PAID");
        assertThat(line.get("title").asText()).isEqualTo("Pix payment");
        assertThat(line.get("counterpartyName").asText()).isEqualTo("Padaria Central (sample)");
        assertThat(line.get("direction").asText()).isEqualTo("OUT");
        assertThat(line.get("amountMinor").asLong()).isEqualTo(1_500);
    }

    @Test
    void otherMovementsShowTheLedgerDescription() {
        JsonNode items = as(ANA_DOCUMENT).get("/me/statement").getBody().get("items");

        JsonNode opening = items.get(items.size() - 1);
        assertThat(opening.get("kind").asText()).isEqualTo("OTHER");
        assertThat(opening.get("title").asText()).isEqualTo("Sample opening deposit");
        assertThat(opening.get("counterpartyName").isNull()).isTrue();
        assertThat(opening.get("direction").asText()).isEqualTo("IN");
        assertThat(opening.get("amountMinor").asLong()).isEqualTo(150_000);
    }

    @Test
    void pagesNewestFirstWithNextBefore() {
        for (int amount = 100; amount <= 300; amount += 100) {
            api.transfer(key(), recipient.email(), amount);
        }

        JsonNode first = api.get("/me/statement?limit=2").getBody();
        JsonNode second = api.get("/me/statement?limit=2&before=" + first.get("nextBefore").asLong()).getBody();

        assertThat(amounts(first)).containsExactly(300L, 200L);
        assertThat(amounts(second)).containsExactly(100L, 100_000L);
        assertThat(first.get("nextBefore").asLong()).isEqualTo(first.get("items").get(1).get("seq").asLong());
        assertThat(second.get("nextBefore").isNull()).isTrue();
    }

    @Test
    void limitOutsideOneToFiftyIs422() {
        for (String limit : List.of("0", "51")) {
            var response = api.get("/me/statement?limit=" + limit);

            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
            assertThat(problemType(response)).isEqualTo(problem("validation"));
        }
    }

    @Test
    void statementNeedsASession() {
        assertThat(api().get("/me/statement").getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    private static List<Long> amounts(JsonNode statement) {
        List<Long> amounts = new ArrayList<>();
        statement.get("items").forEach(line -> amounts.add(line.get("amountMinor").asLong()));
        return amounts;
    }
}
