package dev.vintem.wallet.pix;

import static dev.vintem.wallet.WalletApi.key;
import static dev.vintem.wallet.pix.ChargePaymentApiTest.code;
import static dev.vintem.wallet.pix.ChargePaymentApiTest.pay;
import static org.assertj.core.api.Assertions.assertThat;

import dev.vintem.wallet.WalletTestBase;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;

class ChargePaymentConcurrencyTest extends WalletTestBase {

    @Test
    void sameKeyFromManyTapsPaysOnce() throws Exception {
        var payer = newHolder("Sara Teles", 10_000);
        var api = as(payer);
        var charge = PAYMENTS.charge("Padaria Central (sample)", 2_000);
        String key = key();
        String copyPaste = code(charge, 2_000);

        var start = new CountDownLatch(1);
        List<Future<String>> results = new ArrayList<>();
        try (var pool = Executors.newFixedThreadPool(6)) {
            for (int i = 0; i < 6; i++) {
                results.add(pool.submit(() -> {
                    start.await();
                    return pay(api, key, copyPaste).getBody().get("id").asText();
                }));
            }
            start.countDown();
            List<String> ids = new ArrayList<>();
            for (var result : results) {
                ids.add(result.get());
            }
            assertThat(ids).containsOnly(ids.getFirst());
        }
        assertThat(PAYMENTS.payCalls()).isEqualTo(1);
        assertThat(ledgerBalance(payer.ledgerAccountId())).isEqualTo(8_000);
    }

    @Test
    void twoHoldersPayingOneChargeDebitOnlyOne() throws Exception {
        var ana = newHolder("Tânia Viana", 10_000);
        var bia = newHolder("Ursula Brito", 10_000);
        var charge = PAYMENTS.charge("Padaria Central (sample)", 2_000);
        var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            Future<Integer> first = pool.submit(() -> {
                start.await();
                return pay(as(ana), key(), code(charge, 2_000)).getStatusCode().value();
            });
            Future<Integer> second = pool.submit(() -> {
                start.await();
                return pay(as(bia), key(), code(charge, 2_000)).getStatusCode().value();
            });
            start.countDown();
            assertThat(List.of(first.get(), second.get())).containsExactlyInAnyOrder(201, 409);
        }
        assertThat(ledgerBalance(ana.ledgerAccountId()) + ledgerBalance(bia.ledgerAccountId())).isEqualTo(18_000);
    }
}
