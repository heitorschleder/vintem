package dev.vintem.wallet.pix;

import static dev.vintem.wallet.WalletApi.key;
import static org.assertj.core.api.Assertions.assertThat;

import dev.vintem.wallet.WalletApi;
import dev.vintem.wallet.WalletTestBase;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;

class TransferConcurrencyTest extends WalletTestBase {

    @Test
    void parallelTransfersNeverOverdrawTheWallet() throws Exception {
        TestHolder sender = newHolder("Fabio Nunes", 100_000);
        TestHolder recipient = newHolder("Gabi Torres", 0);
        WalletApi api = as(sender);

        List<Integer> statuses = inParallel(10, () -> api.transfer(key(), recipient.email(), 20_000).getStatusCode().value());

        assertThat(statuses).filteredOn(s -> s == 201).hasSize(5);
        assertThat(statuses).filteredOn(s -> s == 422).hasSize(5);
        assertThat(ledgerBalance(sender.ledgerAccountId())).isZero();
        assertThat(ledgerBalance(recipient.ledgerAccountId())).isEqualTo(100_000);
        assertThat(jdbc.sql("SELECT coalesce(sum(amount_minor), 0) FROM pix_transfer WHERE holder_id = :h AND status = 'COMPLETED'")
                .param("h", sender.id()).query(Long.class).single()).isEqualTo(100_000);
    }

    @Test
    void sameKeyInParallelMovesMoneyOnce() throws Exception {
        TestHolder sender = newHolder("Helena Dias", 10_000);
        TestHolder recipient = newHolder("Igor Lopes", 0);
        WalletApi api = as(sender);
        String key = key();

        List<String> results = inParallel(8, () -> {
            var response = api.transfer(key, recipient.email(), 3_000);
            return response.getStatusCode().value() + ":" + response.getBody().get("id");
        });

        assertThat(results).allMatch(r -> r.startsWith("201:") || r.startsWith("200:"));
        assertThat(results).filteredOn(r -> r.startsWith("201:")).hasSize(1);
        assertThat(results.stream().map(r -> r.substring(4)).distinct()).hasSize(1);
        assertThat(ledgerBalance(sender.ledgerAccountId())).isEqualTo(7_000);
    }

    private static <T> List<T> inParallel(int threads, Callable<T> call) throws Exception {
        var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(threads)) {
            List<Future<T>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return call.call();
                }));
            }
            start.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> future : futures) {
                results.add(future.get());
            }
            return results;
        }
    }
}
