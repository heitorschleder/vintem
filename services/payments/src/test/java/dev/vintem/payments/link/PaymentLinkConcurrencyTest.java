package dev.vintem.payments.link;

import static dev.vintem.payments.link.LinkTestSupport.createLink;
import static dev.vintem.payments.link.LinkTestSupport.key;
import static org.assertj.core.api.Assertions.assertThat;

import dev.vintem.payments.PaymentsApi;
import dev.vintem.payments.PaymentsTestBase;
import dev.vintem.payments.TestMerchants;
import dev.vintem.payments.card.SandboxCards;
import dev.vintem.payments.ledger.LedgerBalances;
import dev.vintem.payments.pix.WalletRail;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;

/** One link, many buyers at once: the money moves exactly once (ADR 0023). */
class PaymentLinkConcurrencyTest extends PaymentsTestBase {

    static final int BUYERS = 6;
    static final int ROUNDS = 10;

    @Autowired
    TestRestTemplate http;

    @Test
    void twoCardsPayOnce() throws Exception {
        var merchant = TestMerchants.create(http);
        String id = createLink(new PaymentsApi(http, merchant.apiKey()), 2_500, null);
        var buyer = new LinkTestSupport(http);

        List<Callable<String>> attempts = new ArrayList<>();
        for (int i = 0; i < BUYERS; i++) {
            attempts.add(() -> {
                var response = buyer.card(id, key(), SandboxCards.fresh(SandboxCards.APPROVED));
                return response.getStatusCode().is2xxSuccessful()
                        ? response.getBody().get("payment").get("status").asText()
                        : response.getBody().get("type").asText();
            });
        }
        List<String> outcomes = race(attempts);

        assertThat(outcomes).filteredOn("CAPTURED"::equals).hasSize(1);
        assertThat(outcomes).filteredOn(o -> o.endsWith("/payment-link-paid") || o.endsWith("/payment-link-payment-in-progress"))
                .hasSize(BUYERS - 1);
        assertThat(LedgerBalances.of(merchant.ledgerAccountId())).isEqualTo(2_500);
    }

    @Test
    void cardAndWalletRacingPayOnce() throws Exception {
        var merchant = TestMerchants.create(http);
        var api = new PaymentsApi(http, merchant.apiKey());
        var buyer = new LinkTestSupport(http);
        var rail = new WalletRail(http);
        UUID wallet = WalletRail.fundedWallet(ROUNDS * 1_000L);

        for (int round = 0; round < ROUNDS; round++) {
            String id = createLink(api, 1_000, null);
            String txid = buyer.pixTxid(id);
            List<String> outcomes = race(List.of(
                    () -> String.valueOf(rail.pay(txid, wallet, "ref-" + UUID.randomUUID()).getStatusCode().value()),
                    () -> String.valueOf(buyer.card(id, key(), SandboxCards.fresh(SandboxCards.APPROVED)).getStatusCode().value())));

            assertThat(outcomes).as("round %d: %s", round, outcomes).filteredOn("200"::equals).hasSize(1);
            assertThat(LinkTestSupport.status(buyer.view(id))).isEqualTo("PAID");
        }
        assertThat(LedgerBalances.of(merchant.ledgerAccountId())).isEqualTo(ROUNDS * 1_000L);
    }

    private static List<String> race(List<Callable<String>> attempts) throws Exception {
        var start = new CountDownLatch(1);
        List<Future<String>> futures = new ArrayList<>();
        try (var pool = Executors.newFixedThreadPool(attempts.size())) {
            for (var attempt : attempts) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return attempt.call();
                }));
            }
            start.countDown();
            List<String> outcomes = new ArrayList<>();
            for (var future : futures) {
                outcomes.add(future.get());
            }
            return outcomes;
        }
    }
}
