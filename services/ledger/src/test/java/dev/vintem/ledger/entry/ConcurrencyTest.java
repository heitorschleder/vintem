package dev.vintem.ledger.entry;

import static org.assertj.core.api.Assertions.assertThat;

import dev.vintem.ledger.LedgerApi;
import dev.vintem.ledger.PostgresTestBase;
import dev.vintem.ledger.error.LedgerException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;

class ConcurrencyTest extends PostgresTestBase {

    @Autowired
    PostingService postingService;

    @Autowired
    TestRestTemplate http;

    @Autowired
    JdbcClient jdbc;

    LedgerApi api;
    UUID cash;

    @BeforeEach
    void setUp() {
        api = new LedgerApi(http);
        cash = api.createAccount("ASSET", "BRL", true);
    }

    static JournalEntryRequest move(UUID from, UUID to, long amount) {
        return new JournalEntryRequest("move", List.of(
                new PostingRequest(from, Direction.DEBIT, amount, "BRL"),
                new PostingRequest(to, Direction.CREDIT, amount, "BRL")));
    }

    /** Wallets are liabilities: debiting one takes money out of it. */
    UUID fundedWallet(long amount) {
        UUID wallet = api.createAccount("LIABILITY", "BRL", false);
        postingService.post(UUID.randomUUID().toString(), move(cash, wallet, amount));
        return wallet;
    }

    /** Runs all tasks at the same instant and waits for them. */
    static <T> List<Future<T>> race(List<Callable<T>> tasks) throws InterruptedException {
        ExecutorService pool = Executors.newFixedThreadPool(tasks.size());
        try {
            var start = new CountDownLatch(1);
            var futures = new ArrayList<Future<T>>();
            for (Callable<T> task : tasks) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return task.call();
                }));
            }
            start.countDown();
            pool.shutdown();
            assertThat(pool.awaitTermination(30, TimeUnit.SECONDS)).as("all tasks finish").isTrue();
            return futures;
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void parallelDebitsNeverOverdraw() throws Exception {
        UUID wallet = fundedWallet(100);
        UUID merchant = api.createAccount("LIABILITY", "BRL", false);
        var succeeded = new AtomicInteger();
        var rejected = new AtomicInteger();

        var tasks = new ArrayList<Callable<Void>>();
        for (int i = 0; i < 20; i++) {
            tasks.add(() -> {
                try {
                    postingService.post(UUID.randomUUID().toString(), move(wallet, merchant, 10));
                    succeeded.incrementAndGet();
                } catch (LedgerException e) {
                    assertThat(e.slug()).isEqualTo("insufficient-balance");
                    rejected.incrementAndGet();
                }
                return null;
            });
        }
        for (Future<Void> future : race(tasks)) {
            future.get();
        }

        assertThat(succeeded).hasValue(10);
        assertThat(rejected).hasValue(10);
        assertThat(api.balanceOf(wallet)).isZero();
        assertThat(api.balanceOf(merchant)).isEqualTo(100);
    }

    @Test
    void crossTransfersDoNotDeadlock() throws Exception {
        UUID a = fundedWallet(1000);
        UUID b = fundedWallet(1000);

        var tasks = new ArrayList<Callable<PostingService.PostResult>>();
        for (int i = 0; i < 50; i++) {
            tasks.add(() -> postingService.post(UUID.randomUUID().toString(), move(a, b, 1)));
            tasks.add(() -> postingService.post(UUID.randomUUID().toString(), move(b, a, 1)));
        }
        for (Future<PostingService.PostResult> future : race(tasks)) {
            future.get();
        }

        assertThat(api.balanceOf(a) + api.balanceOf(b)).isEqualTo(2000);
        assertThat(api.balanceOf(a)).isEqualTo(1000);
    }

    @Test
    void sameKeyInParallelPostsOnce() throws Exception {
        UUID wallet = api.createAccount("LIABILITY", "BRL", false);
        String key = UUID.randomUUID().toString();
        Set<UUID> entryIds = ConcurrentHashMap.newKeySet();

        var tasks = new ArrayList<Callable<Void>>();
        for (int i = 0; i < 10; i++) {
            tasks.add(() -> {
                entryIds.add(postingService.post(key, move(cash, wallet, 250)).entry().id());
                return null;
            });
        }
        for (Future<Void> future : race(tasks)) {
            future.get();
        }

        assertThat(entryIds).hasSize(1);
        assertThat(api.balanceOf(wallet)).isEqualTo(250);
        Long rows = jdbc.sql("select count(*) from journal_entry where idempotency_key = :key")
                .param("key", key).query(Long.class).single();
        assertThat(rows).isEqualTo(1);
    }
}
