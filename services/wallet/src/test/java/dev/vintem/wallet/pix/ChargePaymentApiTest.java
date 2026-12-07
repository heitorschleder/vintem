package dev.vintem.wallet.pix;

import static dev.vintem.wallet.WalletApi.key;
import static dev.vintem.wallet.WalletApi.problem;
import static dev.vintem.wallet.WalletApi.problemType;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import dev.vintem.pix.BrCode;
import dev.vintem.wallet.StubPayments;
import dev.vintem.wallet.WalletApi;
import dev.vintem.wallet.WalletTestBase;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class ChargePaymentApiTest extends WalletTestBase {

    static final String CHARGE_KEY = "7d9f0335-8dcc-4054-9bf9-0dbd61d36906";

    TestHolder payer;
    WalletApi api;

    @BeforeEach
    void holder() {
        payer = newHolder("Olga Pires", 10_000);
        api = as(payer);
    }

    static String code(StubPayments.Charge charge, long amountMinor) {
        return BrCode.payload(CHARGE_KEY, "VINTEM SANDBOX", "SAO PAULO", amountMinor, StubPayments.txid(charge));
    }

    static ResponseEntity<JsonNode> pay(WalletApi api, String key, String copyPaste) {
        return api.post("/pix/charge-payments", key, Map.of("copyPaste", copyPaste));
    }

    @Test
    void payingAChargeDebitsTheHolder() {
        var charge = PAYMENTS.charge("Padaria Central (sample)", 4_590);

        var response = pay(api, key(), code(charge, 4_590));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        JsonNode body = response.getBody();
        assertThat(body.get("status").asText()).isEqualTo("COMPLETED");
        assertThat(body.get("txid").asText()).isEqualTo(StubPayments.txid(charge));
        assertThat(body.get("merchantName").asText()).isEqualTo("Padaria Central (sample)");
        assertThat(body.get("amountMinor").asLong()).isEqualTo(4_590);
        assertThat(body.get("currency").asText()).isEqualTo("BRL");
        assertThat(body.get("paymentId").asText()).isNotBlank();
        assertThat(body.get("createdAt").asText()).isNotBlank();
        assertThat(body.get("completedAt").asText()).isNotBlank();
        assertThat(ledgerBalance(payer.ledgerAccountId())).isEqualTo(10_000 - 4_590);
        assertThat(PAYMENTS.status(charge)).isEqualTo("PAID");

        var fetched = api.get("/pix/charge-payments/" + body.get("id").asText());
        assertThat(fetched.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(fetched.getBody()).isEqualTo(body);
    }

    @Test
    void theAmountComesFromPaymentsNotFromTheCode() {
        var charge = PAYMENTS.charge("Padaria Central (sample)", 4_590);

        var response = pay(api, key(), code(charge, 1));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(response.getBody().get("amountMinor").asLong()).isEqualTo(4_590);
        assertThat(ledgerBalance(payer.ledgerAccountId())).isEqualTo(10_000 - 4_590);
    }

    @Test
    void replaySameKeyReturnsTheSamePayment() {
        var charge = PAYMENTS.charge("Padaria Central (sample)", 1_000);
        String key = key();

        var first = pay(api, key, code(charge, 1_000));
        var second = pay(api, key, code(charge, 1_000));

        assertThat(second.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(second.getHeaders().getFirst("Idempotent-Replayed")).isEqualTo("true");
        assertThat(second.getBody().get("id")).isEqualTo(first.getBody().get("id"));
        assertThat(ledgerBalance(payer.ledgerAccountId())).isEqualTo(9_000);
        assertThat(PAYMENTS.payCalls()).isEqualTo(1);
    }

    @Test
    void sameKeyForAnotherChargeIs409() {
        String key = key();
        pay(api, key, code(PAYMENTS.charge("Padaria Central (sample)", 1_000), 1_000));

        var other = pay(api, key, code(PAYMENTS.charge("Padaria Central (sample)", 2_000), 2_000));

        assertThat(other.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(problemType(other)).isEqualTo(problem("idempotency-conflict"));
        assertThat(ledgerBalance(payer.ledgerAccountId())).isEqualTo(9_000);
    }

    @Test
    void secondPayWithAnotherKeyIs409() {
        var charge = PAYMENTS.charge("Padaria Central (sample)", 1_000);
        pay(api, key(), code(charge, 1_000));

        var again = pay(api, key(), code(charge, 1_000));

        assertThat(again.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(problemType(again)).isEqualTo(problem("charge-already-paid"));
        assertThat(ledgerBalance(payer.ledgerAccountId())).isEqualTo(9_000);
    }

    @Test
    void insufficientBalanceFailsAndReleasesTheKey() {
        var poor = newHolder("Paulo Ramos", 500);
        var poorApi = as(poor);
        var charge = PAYMENTS.charge("Padaria Central (sample)", 1_000);
        String key = key();

        var refused = pay(poorApi, key, code(charge, 1_000));

        assertThat(refused.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(problemType(refused)).isEqualTo(problem("insufficient-balance"));
        assertThat(refused.getBody().get("detail").asText()).contains("charge");
        assertThat(ledgerBalance(poor.ledgerAccountId())).isEqualTo(500);
        assertThat(jdbc.sql("SELECT status FROM pix_charge_payment WHERE holder_id = :holder").param("holder", poor.id())
                .query(String.class).single()).isEqualTo("FAILED");

        deposit(poor.ledgerAccountId(), 1_000);
        var retried = pay(poorApi, key, code(charge, 1_000));
        assertThat(retried.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(ledgerBalance(poor.ledgerAccountId())).isEqualTo(500);
    }

    @Test
    void expiredChargeIs422AndNothingIsReserved() {
        var charge = PAYMENTS.charge("Padaria Central (sample)", 1_000, Instant.now().minusSeconds(5));

        var response = pay(api, key(), code(charge, 1_000));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(problemType(response)).isEqualTo(problem("charge-expired"));
        assertThat(PAYMENTS.payCalls()).isZero();
        assertThat(ledgerBalance(payer.ledgerAccountId())).isEqualTo(10_000);
    }

    @Test
    void chargeBeingPaidElsewhereIs409() {
        var charge = PAYMENTS.charge("Padaria Central (sample)", 1_000);
        PAYMENTS.answerNextPay(charge, 409, "charge-payment-in-progress");

        var response = pay(api, key(), code(charge, 1_000));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(problemType(response)).isEqualTo(problem("charge-payment-in-progress"));
        assertThat(ledgerBalance(payer.ledgerAccountId())).isEqualTo(10_000);
    }

    @Test
    void paymentsRefusingForAnotherReasonIs422Rejected() {
        var charge = PAYMENTS.charge("Padaria Central (sample)", 1_000);
        PAYMENTS.answerNextPay(charge, 401, "unauthenticated");

        var response = pay(api, key(), code(charge, 1_000));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(problemType(response)).isEqualTo(problem("charge-payment-rejected"));
        assertThat(jdbc.sql("SELECT failure_reason FROM pix_charge_payment WHERE holder_id = :holder").param("holder", payer.id())
                .query(String.class).single()).isEqualTo("payments-rejected");
    }

    @Test
    void personCodeIs422() {
        var response = pay(api, key(), BrCode.staticPayload(payer.randomKey(), "Olga Pires", "SAO PAULO", 100L));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(problemType(response)).isEqualTo(problem("validation"));
    }

    @Test
    void aboveTheLimitIs422() {
        var charge = PAYMENTS.charge("Padaria Central (sample)", 500_001);

        var response = pay(api, key(), code(charge, 500_001));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(problemType(response)).isEqualTo(problem("limit-exceeded"));
        assertThat(PAYMENTS.payCalls()).isZero();
    }

    @Test
    void missingIdempotencyKeyIs400() {
        var response = pay(api, null, code(PAYMENTS.charge("Padaria Central (sample)", 100), 100));
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void otherHoldersPaymentIs404() {
        var charge = PAYMENTS.charge("Padaria Central (sample)", 1_000);
        String id = pay(api, key(), code(charge, 1_000)).getBody().get("id").asText();

        var response = as(newHolder("Quitéria Lopes", 0)).get("/pix/charge-payments/" + id);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(problemType(response)).isEqualTo(problem("charge-payment-not-found"));
    }

    @Test
    void chargePaymentsNeedASession() {
        assertThat(pay(api(), key(), "000201").getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }
}
