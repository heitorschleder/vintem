package dev.vintem.payments.pix;

import static dev.vintem.payments.PaymentsApi.key;
import static dev.vintem.payments.PaymentsApi.pixRequest;
import static org.assertj.core.api.Assertions.assertThat;

import dev.vintem.payments.PaymentsApi;
import dev.vintem.payments.PaymentsTestBase;
import dev.vintem.payments.ledger.LedgerBalances;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;

class WalletRailConcurrencyTest extends PaymentsTestBase {

    static final UUID MERCHANT_ID = UUID.fromString(MERCHANT);
    static final int PAYERS = 8;

    @Autowired
    TestRestTemplate http;

    @Test
    void manyWalletsPayingOneChargeDebitOnlyOne() throws Exception {
        var rail = new WalletRail(http);
        String txid = new PaymentsApi(http).post("/payments/pix", key(), pixRequest(1_000)).getBody().get("pix").get("txid").asText();
        List<UUID> payers = new ArrayList<>();
        for (int i = 0; i < PAYERS; i++) {
            payers.add(WalletRail.fundedWallet(5_000));
        }
        long merchantBefore = LedgerBalances.of(MERCHANT_ID);

        var start = new CountDownLatch(1);
        List<Future<Integer>> results = new ArrayList<>();
        try (var pool = Executors.newFixedThreadPool(PAYERS)) {
            for (UUID payer : payers) {
                results.add(pool.submit(() -> {
                    start.await();
                    return rail.pay(txid, payer, "ref-" + payer).getStatusCode().value();
                }));
            }
            start.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (var result : results) {
                statuses.add(result.get());
            }

            assertThat(statuses).filteredOn(s -> s == 200).hasSize(1);
            assertThat(statuses).filteredOn(s -> s == 409).hasSize(PAYERS - 1);
        }
        assertThat(LedgerBalances.of(MERCHANT_ID)).isEqualTo(merchantBefore + 1_000);
        assertThat(payers.stream().mapToLong(LedgerBalances::of).sum()).isEqualTo(PAYERS * 5_000L - 1_000);
    }
}
