package dev.vintem.payments.pix;

import static dev.vintem.payments.PaymentsApi.key;
import static dev.vintem.payments.PaymentsApi.pixRequest;
import static dev.vintem.payments.PaymentsApi.problem;
import static dev.vintem.payments.PaymentsApi.problemType;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import dev.vintem.payments.PaymentsApi;
import dev.vintem.payments.PaymentsTestBase;
import dev.vintem.payments.ledger.LedgerBalances;
import dev.vintem.payments.ledger.LedgerProperties;
import dev.vintem.payments.payment.PendingOperationResumer;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Refunds of a Pix charge paid from a Vintém wallet go back to that wallet (ADR 0020). */
class WalletRefundApiTest extends PaymentsTestBase {

    static final UUID MERCHANT_ID = UUID.fromString(MERCHANT);
    static final UUID CASH = UUID.fromString("00000000-0000-4000-8000-000000000001");

    @Autowired
    TestRestTemplate http;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    LedgerProperties ledgerAccounts;

    @Autowired
    PendingOperationResumer resumer;

    PaymentsApi api;
    WalletRail rail;

    @BeforeEach
    void setUp() {
        api = new PaymentsApi(http);
        rail = new WalletRail(http);
    }

    /** A Pix charge paid from a fresh wallet holding 10 000; returns {paymentId, payer, txid}. */
    Object[] walletPaid(long amountMinor, String reference) {
        UUID payer = WalletRail.fundedWallet(10_000);
        JsonNode charge = api.post("/payments/pix", key(), pixRequest(amountMinor)).getBody();
        String txid = charge.get("pix").get("txid").asText();
        assertThat(rail.pay(txid, payer, reference).getStatusCode()).isEqualTo(HttpStatus.OK);
        return new Object[] {UUID.fromString(charge.get("id").asText()), payer, txid};
    }

    ResponseEntity<JsonNode> refund(UUID paymentId, long amountMinor) {
        return api.post("/payments/" + paymentId + "/refunds", key(), Map.of("amountMinor", amountMinor));
    }

    List<UUID> refundEntries(UUID paymentId) {
        return jdbc.sql("""
                        SELECT ledger_entry_id FROM payment_operation
                        WHERE payment_id = :id AND type = 'REFUND' AND status = 'SUCCEEDED' ORDER BY created_at
                        """)
                .param("id", paymentId).query(UUID.class).list();
    }

    @Test
    void fullRefundCreditsThePayersWallet() {
        long merchantBefore = LedgerBalances.of(MERCHANT_ID);
        Object[] paid = walletPaid(4590, "ref-" + UUID.randomUUID());
        UUID id = (UUID) paid[0];
        UUID payer = (UUID) paid[1];

        ResponseEntity<JsonNode> refund = refund(id, 4590);

        assertThat(refund.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(refund.getBody().get("status").asText()).isEqualTo("REFUNDED");
        assertThat(LedgerBalances.of(payer)).isEqualTo(10_000);
        assertThat(LedgerBalances.of(MERCHANT_ID)).isEqualTo(merchantBefore);
        JsonNode entry = WalletRail.ledgerEntry(refundEntries(id).getFirst());
        assertThat(entry.get("description").asText()).isEqualTo("Refund from Padaria Central (sample)");
        assertThat(entry.get("postings").findValuesAsText("accountId")).containsExactlyInAnyOrder(payer.toString(), MERCHANT);
    }

    @Test
    void partialRefundsEachCreditTheWallet() {
        Object[] paid = walletPaid(5_000, "ref-" + UUID.randomUUID());
        UUID id = (UUID) paid[0];
        UUID payer = (UUID) paid[1];

        assertThat(refund(id, 1_500).getBody().get("status").asText()).isEqualTo("PARTIALLY_REFUNDED");
        assertThat(refund(id, 2_000).getBody().get("status").asText()).isEqualTo("PARTIALLY_REFUNDED");
        ResponseEntity<JsonNode> tooMuch = refund(id, 1_501);

        assertThat(LedgerBalances.of(payer)).isEqualTo(10_000 - 5_000 + 3_500);
        assertThat(tooMuch.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(problemType(tooMuch)).isEqualTo(problem("amount-exceeds-available"));
        assertThat(refundEntries(id)).hasSize(2);
    }

    @Test
    void sandboxBankPaidChargeStillCreditsPixClearing() {
        JsonNode charge = api.post("/payments/pix", key(), pixRequest(2_000)).getBody();
        UUID id = UUID.fromString(charge.get("id").asText());
        assertThat(api.post("/sandbox/pix/" + charge.get("pix").get("txid").asText() + "/pay", null, null).getStatusCode())
                .isEqualTo(HttpStatus.OK);

        assertThat(refund(id, 2_000).getStatusCode()).isEqualTo(HttpStatus.OK);

        JsonNode entry = WalletRail.ledgerEntry(refundEntries(id).getFirst());
        assertThat(entry.get("postings").findValuesAsText("accountId"))
                .containsExactlyInAnyOrder(ledgerAccounts.pixClearingAccount().toString(), MERCHANT);
        assertThat(entry.get("description").asText()).startsWith("Pix refund for payment");
        assertThat(jdbc.sql("SELECT payer_account_id FROM payment_operation WHERE payment_id = :id AND type = 'REFUND'")
                .param("id", id).query(UUID.class).optional()).isEmpty();
    }

    @Test
    void merchantWithoutBalanceGetsTheMerchantsError() {
        Object[] paid = walletPaid(300, "ref-" + UUID.randomUUID());
        UUID id = (UUID) paid[0];
        UUID payer = (UUID) paid[1];
        long drained = LedgerBalances.of(MERCHANT_ID);
        moveMerchantBalance(drained, true);
        try {
            ResponseEntity<JsonNode> refund = refund(id, 300);

            assertThat(refund.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
            assertThat(problemType(refund)).isEqualTo(problem("insufficient-balance"));
            assertThat(refund.getBody().get("detail").asText()).doesNotContain("payer");
            assertThat(LedgerBalances.of(payer)).isEqualTo(10_000 - 300);
        } finally {
            moveMerchantBalance(drained, false);
        }
    }

    @Test
    void railReplayAfterARefundStillAnswersTheSettlement() {
        String reference = "ref-" + UUID.randomUUID();
        Object[] paid = walletPaid(1_000, reference);
        UUID payer = (UUID) paid[1];
        String txid = (String) paid[2];
        UUID settlementEntry = jdbc.sql("""
                        SELECT ledger_entry_id FROM payment_operation WHERE payment_id = :id AND type = 'PIX_SETTLEMENT'
                        """)
                .param("id", paid[0]).query(UUID.class).single();
        assertThat(refund((UUID) paid[0], 1_000).getStatusCode()).isEqualTo(HttpStatus.OK);

        ResponseEntity<JsonNode> replay = rail.pay(txid, payer, reference);

        assertThat(replay.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(replay.getBody().get("ledgerEntryId").asText()).isEqualTo(settlementEntry.toString());
        assertThat(LedgerBalances.of(payer)).isEqualTo(10_000);
    }

    @Test
    void railReplayWhileARefundIsPendingStillAnswersTheSettlement() {
        String reference = "ref-" + UUID.randomUUID();
        Object[] paid = walletPaid(1_000, reference);
        UUID payer = (UUID) paid[1];
        UUID settlementEntry = jdbc.sql("""
                        SELECT ledger_entry_id FROM payment_operation WHERE payment_id = :id AND type = 'PIX_SETTLEMENT'
                        """)
                .param("id", paid[0]).query(UUID.class).single();
        // The merchant's refund is waiting for the ledger; another caller holds its lease.
        UUID refund = pendingWalletRefund((UUID) paid[0], payer, 1_000, Instant.now());
        jdbc.sql("UPDATE payment_operation SET in_flight_until = now() + interval '1 hour' WHERE id = :id").param("id", refund).update();
        try {
            ResponseEntity<JsonNode> replay = rail.pay((String) paid[2], payer, reference);

            assertThat(replay.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(replay.getBody().get("ledgerEntryId").asText()).isEqualTo(settlementEntry.toString());
            assertThat(LedgerBalances.of(payer)).isEqualTo(10_000 - 1_000);
        } finally {
            jdbc.sql("UPDATE payment_operation SET status = 'FAILED', failure_reason = 'test' WHERE id = :id").param("id", refund).update();
        }
    }

    @Test
    void aRefundLeftPendingIsResumedIntoTheWallet() {
        Object[] paid = walletPaid(2_500, "ref-" + UUID.randomUUID());
        UUID payer = (UUID) paid[1];
        UUID refund = pendingWalletRefund((UUID) paid[0], payer, 2_500, Instant.now().minus(Duration.ofHours(1)));

        resumer.resumeDue(Duration.ZERO);

        assertThat(jdbc.sql("SELECT status FROM payment_operation WHERE id = :id").param("id", refund).query(String.class).single())
                .isEqualTo("SUCCEEDED");
        assertThat(LedgerBalances.of(payer)).isEqualTo(10_000);
        // The resumer also finishes other tests' operations on the shared merchant, so the entry is checked, not its balance.
        JsonNode entry = WalletRail.ledgerEntry(refundEntries((UUID) paid[0]).getFirst());
        assertThat(entry.get("description").asText()).isEqualTo("Refund from Padaria Central (sample)");
        assertThat(entry.get("postings").findValuesAsText("accountId")).containsExactlyInAnyOrder(payer.toString(), MERCHANT);
        assertThat(api.get("/payments/" + paid[0]).getBody().get("status").asText()).isEqualTo("REFUNDED");
    }

    /** A REFUND reserved the way {@code PaymentService.refund} reserves one for a wallet-paid charge, not posted yet. */
    private UUID pendingWalletRefund(UUID paymentId, UUID payer, long amountMinor, Instant createdAt) {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                        INSERT INTO payment_operation (id, payment_id, type, amount_minor, status, created_at, payer_account_id)
                        VALUES (:id, :paymentId, 'REFUND', :amount, 'PENDING', :at, :payer)
                        """)
                .param("id", id).param("paymentId", paymentId).param("amount", amountMinor)
                .param("at", Timestamp.from(createdAt)).param("payer", payer).update();
        return id;
    }

    @Test
    void theRefundRowRecordsThePayerWithoutItsReference() {
        Object[] paid = walletPaid(800, "ref-" + UUID.randomUUID());
        assertThat(refund((UUID) paid[0], 800).getStatusCode()).isEqualTo(HttpStatus.OK);

        var row = jdbc.sql("SELECT payer_account_id, payer_reference FROM payment_operation WHERE payment_id = :id AND type = 'REFUND'")
                .param("id", paid[0])
                .query((rs, n) -> new Object[] {rs.getObject(1, UUID.class), rs.getString(2)})
                .single();
        assertThat(row[0]).isEqualTo(paid[1]);
        assertThat(row[1]).isNull();
    }

    /** Direct ledger entry between the merchant wallet and sandbox cash. */
    private void moveMerchantBalance(long amount, boolean out) {
        var postings = List.of(
                Map.of("accountId", out ? MERCHANT_ID : CASH, "direction", "DEBIT", "amountMinor", amount, "currency", "BRL"),
                Map.of("accountId", out ? CASH : MERCHANT_ID, "direction", "CREDIT", "amountMinor", amount, "currency", "BRL"));
        var headers = new HttpHeaders();
        headers.set("Idempotency-Key", "test-" + UUID.randomUUID());
        var response = http.postForEntity(ledgerUrl() + "/journal-entries",
                new HttpEntity<>(Map.of("description", "test transfer", "postings", postings), headers), String.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
    }
}
