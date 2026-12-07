package dev.vintem.wallet.pix;

import static dev.vintem.wallet.WalletApi.key;
import static dev.vintem.wallet.WalletApi.problem;
import static dev.vintem.wallet.WalletApi.problemType;
import static dev.vintem.wallet.pix.ChargePaymentApiTest.code;
import static dev.vintem.wallet.pix.ChargePaymentApiTest.pay;
import static org.assertj.core.api.Assertions.assertThat;

import dev.vintem.wallet.WalletApi;
import dev.vintem.wallet.WalletTestBase;
import java.time.Duration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;

class ChargePaymentOutageTest extends WalletTestBase {

    @Autowired
    PendingChargePaymentResumer resumer;

    TestHolder payer;
    WalletApi api;

    @BeforeEach
    void holder() {
        payer = newHolder("Rita Duarte", 10_000);
        api = as(payer);
    }

    @Test
    void paymentsOutageLeavesItPendingAndRetryFinishes() {
        var charge = PAYMENTS.charge("Padaria Central (sample)", 3_000);
        String key = key();
        String copyPaste = code(charge, 3_000);
        // Read works, the pay call fails: payments went down in between.
        PAYMENTS.answerNextPay(charge, 503, "internal");

        var down = pay(api, key, copyPaste);

        assertThat(down.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(problemType(down)).isEqualTo(problem("payments-unavailable"));
        assertThat(down.getHeaders().getFirst("Retry-After")).isEqualTo("2");
        assertThat(jdbc.sql("SELECT status FROM pix_charge_payment WHERE holder_id = :holder").param("holder", payer.id())
                .query(String.class).single()).isEqualTo("PENDING");

        var retried = pay(api, key, copyPaste);

        assertThat(retried.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(retried.getBody().get("status").asText()).isEqualTo("COMPLETED");
        assertThat(ledgerBalance(payer.ledgerAccountId())).isEqualTo(7_000);
    }

    @Test
    void aLostResponseIsFinishedByTheRetryWithoutASecondDebit() {
        var charge = PAYMENTS.charge("Padaria Central (sample)", 3_000);
        String key = key();
        PAYMENTS.loseNextPayResponse();

        assertThat(pay(api, key, code(charge, 3_000)).getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        var retried = pay(api, key, code(charge, 3_000));

        assertThat(retried.getBody().get("status").asText()).isEqualTo("COMPLETED");
        assertThat(ledgerBalance(payer.ledgerAccountId())).isEqualTo(7_000);
    }

    @Test
    void resumerFinishesAPendingPayment() {
        var charge = PAYMENTS.charge("Padaria Central (sample)", 3_000);
        PAYMENTS.loseNextPayResponse();
        pay(api, key(), code(charge, 3_000));

        assertThat(resumer.resume()).isZero();
        clock.advance(Duration.ofSeconds(11));
        assertThat(resumer.resume()).isEqualTo(1);

        assertThat(jdbc.sql("SELECT status FROM pix_charge_payment WHERE holder_id = :holder").param("holder", payer.id())
                .query(String.class).single()).isEqualTo("COMPLETED");
        assertThat(ledgerBalance(payer.ledgerAccountId())).isEqualTo(7_000);
    }
}
