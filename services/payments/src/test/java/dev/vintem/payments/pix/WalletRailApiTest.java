package dev.vintem.payments.pix;

import static dev.vintem.payments.PaymentsApi.key;
import static dev.vintem.payments.PaymentsApi.pixRequest;
import static dev.vintem.payments.PaymentsApi.problem;
import static dev.vintem.payments.PaymentsApi.problemType;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import dev.vintem.payments.MutableClock;
import dev.vintem.payments.PaymentsApi;
import dev.vintem.payments.PaymentsTestBase;
import dev.vintem.payments.ledger.LedgerBalances;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;

class WalletRailApiTest extends PaymentsTestBase {

    static final UUID MERCHANT_ID = UUID.fromString(MERCHANT);

    @Autowired
    TestRestTemplate http;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    MutableClock clock;

    PaymentsApi api;
    WalletRail rail;

    @BeforeEach
    void setUp() {
        api = new PaymentsApi(http);
        rail = new WalletRail(http);
    }

    @AfterEach
    void resetClock() {
        clock.reset();
    }

    JsonNode charge(long amountMinor) {
        return api.post("/payments/pix", key(), pixRequest(amountMinor)).getBody();
    }

    static String txid(JsonNode charge) {
        return charge.get("pix").get("txid").asText();
    }

    @Test
    void readsAChargeByTxid() {
        JsonNode charge = charge(4590);

        ResponseEntity<JsonNode> read = rail.charge(txid(charge));

        assertThat(read.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode body = read.getBody();
        assertThat(body.get("paymentId").asText()).isEqualTo(charge.get("id").asText());
        assertThat(body.get("txid").asText()).isEqualTo(txid(charge));
        assertThat(body.get("merchantName").asText()).isEqualTo("Padaria Central (sample)");
        assertThat(body.get("amountMinor").asLong()).isEqualTo(4590);
        assertThat(body.get("currency").asText()).isEqualTo("BRL");
        assertThat(body.get("status").asText()).isEqualTo("PENDING");
        assertThat(body.get("expiresAt").asText()).isNotBlank();
    }

    @Test
    void unknownTxidIs404() {
        ResponseEntity<JsonNode> read = rail.charge("NOPE");
        assertThat(read.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(problemType(read)).isEqualTo(problem("payment-not-found"));
        assertThat(rail.pay("NOPE", WalletRail.fundedWallet(0), "ref-" + UUID.randomUUID()).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void payDebitsThePayerAndCreditsTheMerchantOnce() {
        UUID payer = WalletRail.fundedWallet(10_000);
        long merchantBefore = LedgerBalances.of(MERCHANT_ID);
        JsonNode charge = charge(4590);

        ResponseEntity<JsonNode> paid = rail.pay(txid(charge), payer, "wallet:charge-payment:1");

        assertThat(paid.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode body = paid.getBody();
        assertThat(body.get("paymentId").asText()).isEqualTo(charge.get("id").asText());
        assertThat(body.get("status").asText()).isEqualTo("PAID");
        assertThat(body.get("merchantName").asText()).isEqualTo("Padaria Central (sample)");
        assertThat(body.get("amountMinor").asLong()).isEqualTo(4590);
        assertThat(LedgerBalances.of(payer)).isEqualTo(10_000 - 4590);
        assertThat(LedgerBalances.of(MERCHANT_ID)).isEqualTo(merchantBefore + 4590);
        JsonNode entry = WalletRail.ledgerEntry(UUID.fromString(body.get("ledgerEntryId").asText()));
        assertThat(entry.get("postings")).hasSize(2);
        assertThat(entry.get("postings").findValuesAsText("accountId")).containsExactlyInAnyOrder(payer.toString(), MERCHANT);

        UUID id = UUID.fromString(charge.get("id").asText());
        assertThat(api.get("/payments/" + id).getBody().get("status").asText()).isEqualTo("PAID");
        assertThat(jdbc.sql("SELECT type FROM outbox_message WHERE message_key = CAST(:id AS text) ORDER BY id")
                .param("id", id).query(String.class).list())
                .containsExactly("payment.pending", "payment.captured");
    }

    @Test
    void replaySameReferenceReturnsTheSameResult() {
        UUID payer = WalletRail.fundedWallet(10_000);
        String txid = txid(charge(1_000));

        JsonNode first = rail.pay(txid, payer, "ref-replay").getBody();
        ResponseEntity<JsonNode> second = rail.pay(txid, payer, "ref-replay");

        assertThat(second.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(second.getBody()).isEqualTo(first);
        assertThat(LedgerBalances.of(payer)).isEqualTo(9_000);
    }

    @Test
    void secondPayWithAnotherReferenceIs409() {
        UUID payer = WalletRail.fundedWallet(10_000);
        UUID other = WalletRail.fundedWallet(10_000);
        String txid = txid(charge(1_000));
        rail.pay(txid, payer, "ref-a");

        ResponseEntity<JsonNode> again = rail.pay(txid, payer, "ref-b");
        ResponseEntity<JsonNode> someoneElse = rail.pay(txid, other, "ref-c");

        assertThat(again.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(problemType(again)).isEqualTo(problem("charge-already-paid"));
        assertThat(someoneElse.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(LedgerBalances.of(payer)).isEqualTo(9_000);
        assertThat(LedgerBalances.of(other)).isEqualTo(10_000);
    }

    @Test
    void insufficientBalanceLeavesTheChargePayable() {
        UUID poor = WalletRail.fundedWallet(500);
        long merchantBefore = LedgerBalances.of(MERCHANT_ID);
        JsonNode charge = charge(1_000);

        ResponseEntity<JsonNode> refused = rail.pay(txid(charge), poor, "ref-poor");

        assertThat(refused.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(problemType(refused)).isEqualTo(problem("insufficient-balance"));
        assertThat(refused.getBody().get("detail").asText()).contains("payer");
        assertThat(LedgerBalances.of(poor)).isEqualTo(500);
        assertThat(rail.charge(txid(charge)).getBody().get("status").asText()).isEqualTo("PENDING");

        ResponseEntity<JsonNode> bank = api.post("/sandbox/pix/" + txid(charge) + "/pay", null, null);
        assertThat(bank.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(LedgerBalances.of(MERCHANT_ID)).isEqualTo(merchantBefore + 1_000);
    }

    @Test
    void expiredChargeIs422() {
        var request = pixRequest(1_000);
        request.put("expiresInSeconds", 60);
        JsonNode charge = api.post("/payments/pix", key(), request).getBody();
        UUID payer = WalletRail.fundedWallet(10_000);
        clock.advance(Duration.ofSeconds(61));

        assertThat(rail.charge(txid(charge)).getBody().get("status").asText()).isEqualTo("EXPIRED");
        ResponseEntity<JsonNode> paid = rail.pay(txid(charge), payer, "ref-late");

        assertThat(paid.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(problemType(paid)).isEqualTo(problem("pix-charge-expired"));
        assertThat(LedgerBalances.of(payer)).isEqualTo(10_000);
    }

    @Test
    void payingFromTheMerchantsOwnAccountIs422() {
        ResponseEntity<JsonNode> paid = rail.pay(txid(charge(1_000)), MERCHANT_ID, "ref-self");
        assertThat(paid.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(problemType(paid)).isEqualTo(problem("validation"));
    }

    @Test
    void payerAccountTheLedgerRefusesIs422AndFinal() {
        JsonNode charge = charge(1_000);

        // No such ledger account: the ledger refuses the entry, and no retry will change that.
        ResponseEntity<JsonNode> paid = rail.pay(txid(charge), UUID.randomUUID(), "ref-unknown-account");

        assertThat(paid.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(problemType(paid)).isEqualTo(problem("ledger-rejected"));
        assertThat(rail.charge(txid(charge)).getBody().get("status").asText()).isEqualTo("PENDING");
    }

    @Test
    void missingOrWrongTokenIs401() {
        String txid = txid(charge(1_000));
        UUID payer = WalletRail.fundedWallet(10_000);

        assertThat(new WalletRail(http, null).charge(txid).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(new WalletRail(http, "wrong").pay(txid, payer, "ref-x").getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(LedgerBalances.of(payer)).isEqualTo(10_000);
    }

    @Test
    void chargeBeingPaidByOtherPayerIs409() {
        JsonNode charge = charge(1_000);
        UUID paymentId = UUID.fromString(charge.get("id").asText());
        UUID someoneElse = WalletRail.fundedWallet(10_000);
        pendingSettlement(paymentId, someoneElse, "ref-in-flight");

        ResponseEntity<JsonNode> walletPay = rail.pay(txid(charge), WalletRail.fundedWallet(10_000), "ref-late");
        ResponseEntity<JsonNode> bankPay = api.post("/sandbox/pix/" + txid(charge) + "/pay", null, null);

        assertThat(walletPay.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(problemType(walletPay)).isEqualTo(problem("charge-payment-in-progress"));
        assertThat(bankPay.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(problemType(bankPay)).isEqualTo(problem("charge-payment-in-progress"));
    }

    @Test
    void retryOfAPendingSettlementWithTheSameReferenceFinishesIt() {
        JsonNode charge = charge(1_000);
        UUID paymentId = UUID.fromString(charge.get("id").asText());
        UUID payer = WalletRail.fundedWallet(10_000);
        pendingSettlement(paymentId, payer, "ref-resume");

        ResponseEntity<JsonNode> paid = rail.pay(txid(charge), payer, "ref-resume");

        assertThat(paid.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(paid.getBody().get("status").asText()).isEqualTo("PAID");
        assertThat(LedgerBalances.of(payer)).isEqualTo(9_000);
    }

    @Test
    void ownSettlementBeingPostedByAnotherCallerIs503() {
        JsonNode charge = charge(1_000);
        UUID paymentId = UUID.fromString(charge.get("id").asText());
        UUID payer = WalletRail.fundedWallet(10_000);
        pendingSettlement(paymentId, payer, "ref-leased");
        // Payments' own resumer holds the lease and is posting it right now.
        jdbc.sql("UPDATE payment_operation SET in_flight_until = now() + interval '1 minute' WHERE payer_reference = 'ref-leased'").update();

        ResponseEntity<JsonNode> paid = rail.pay(txid(charge), payer, "ref-leased");

        // Not a conflict: the wallet must keep its payment PENDING and retry, since the money may still move.
        assertThat(paid.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(problemType(paid)).isEqualTo(problem("settlement-pending"));
        assertThat(paid.getHeaders().getFirst("Retry-After")).isEqualTo("2");
    }

    /** A wallet settlement reserved but not posted yet, as a payments crash between the two steps leaves it. */
    void pendingSettlement(UUID paymentId, UUID payer, String reference) {
        jdbc.sql("""
                        INSERT INTO payment_operation (id, payment_id, type, amount_minor, status, created_at, payer_account_id, payer_reference)
                        VALUES (:id, :payment, 'PIX_SETTLEMENT', 1000, 'PENDING', :now, :payer, :reference)
                        """)
                .param("id", UUID.randomUUID()).param("payment", paymentId).param("now", Timestamp.from(Instant.now()))
                .param("payer", payer).param("reference", reference)
                .update();
    }
}
