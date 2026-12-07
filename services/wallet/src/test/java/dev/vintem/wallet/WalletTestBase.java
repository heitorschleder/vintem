package dev.vintem.wallet;

import com.fasterxml.jackson.databind.JsonNode;
import dev.vintem.ledger.LedgerApplication;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * Shared infrastructure for every wallet integration test: one Postgres 16 with the {@code ledger}
 * and {@code wallet} databases, one Redis 7 for the per-address sign-in throttle, and the real ledger
 * service running in this JVM, with {@link StubPayments} for payments' wallet rail. The resumers are
 * off; tests call them directly.
 *
 * <p>Every request comes from 127.0.0.1, so the address budget is raised out of the way here;
 * {@code AddressThrottleApiTest} sets a small one.
 *
 * <p>Ana and Bruno (seed) are only read by tests. Tests that move money or lock a holder create
 * their own holders with {@link #newHolder}, so test order never matters.
 */
@SpringBootTest(
        classes = WalletApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                WalletApplication.CONFIG_NAME,
                "vintem.wallet.scheduling.enabled=false",
                "vintem.wallet.address-throttle.max-attempts=10000",
                "spring.flyway.locations=classpath:db/wallet,classpath:db/wallet-seed"})
@Import(WalletTestBase.TestClock.class)
public abstract class WalletTestBase {

    @TestConfiguration
    static class TestClock {
        @Bean
        @Primary
        MutableClock mutableClock() {
            return new MutableClock();
        }
    }

    public static final String PASSWORD = "vintem-sandbox";
    public static final String ANA_DOCUMENT = "52998224725";
    public static final String BRUNO_DOCUMENT = "11144477735";
    public static final UUID ANA_ACCOUNT = UUID.fromString("00000000-0000-4000-8000-000000000003");
    public static final UUID BRUNO_ACCOUNT = UUID.fromString("00000000-0000-4000-8000-000000000004");
    static final UUID SANDBOX_CASH = UUID.fromString("00000000-0000-4000-8000-000000000001");
    /** BCrypt of {@link #PASSWORD}, the same literal as the seed. */
    static final String PASSWORD_HASH = "$2y$10$YCwuMXh6rzfi2xKjl.xjYebyMLjvux4uVbTT4UsBBKSeGxIu/GVQK";

    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine").withDatabaseName("ledger");
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);
    static final ConfigurableApplicationContext LEDGER;
    /** Payments' wallet rail, played by a stub that posts real ledger entries. */
    protected static final StubPayments PAYMENTS = new StubPayments(WalletTestBase::ledgerUrl);

    static {
        POSTGRES.start();
        REDIS.start();
        try (var connection = DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())) {
            connection.createStatement().execute("CREATE DATABASE wallet");
        } catch (SQLException e) {
            throw new IllegalStateException("could not create the wallet database", e);
        }
        // Command-line arguments outrank the ledger's application.yml, default properties would not.
        LEDGER = new SpringApplicationBuilder(LedgerApplication.class).run(
                "--server.port=0",
                "--spring.datasource.url=" + POSTGRES.getJdbcUrl(),
                "--spring.datasource.username=" + POSTGRES.getUsername(),
                "--spring.datasource.password=" + POSTGRES.getPassword(),
                "--spring.flyway.locations=classpath:db/migration,classpath:db/seed");
    }

    public static String ledgerUrl() {
        return "http://localhost:" + LEDGER.getEnvironment().getProperty("local.server.port");
    }

    @DynamicPropertySource
    static void infrastructure(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> POSTGRES.getJdbcUrl().replace("/ledger", "/wallet"));
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("vintem.wallet.ledger.base-url", WalletTestBase::ledgerUrl);
        registry.add("vintem.wallet.payments.base-url", PAYMENTS::url);
        registry.add("vintem.wallet.payments.token", () -> StubPayments.TOKEN);
        registry.add("vintem.wallet.address-throttle.redis-url",
                () -> "redis://" + REDIS.getHost() + ":" + REDIS.getMappedPort(6379));
    }

    /** Empties every rate limit budget. */
    protected static void flushRedis() throws Exception {
        var result = REDIS.execInContainer("redis-cli", "FLUSHALL");
        if (result.getExitCode() != 0) {
            throw new IllegalStateException("FLUSHALL failed: " + result.getStderr());
        }
    }

    /** Redis stops answering (the connection stays open), the way a hung server looks to a client. */
    protected static void pauseRedis() {
        REDIS.getDockerClient().pauseContainerCmd(REDIS.getContainerId()).exec();
    }

    protected static void unpauseRedis() {
        REDIS.getDockerClient().unpauseContainerCmd(REDIS.getContainerId()).exec();
    }

    @Autowired
    protected TestRestTemplate http;

    @Autowired
    protected JdbcClient jdbc;

    @Autowired
    protected MutableClock clock;

    @AfterEach
    void resetClock() {
        clock.reset();
        PAYMENTS.reset();
    }

    protected WalletApi api() {
        return new WalletApi(http);
    }

    /** A holder created by a test: its own ledger wallet, its four Pix keys and an opening deposit. */
    public record TestHolder(UUID id, String name, String document, UUID ledgerAccountId, String email, String randomKey) {}

    protected TestHolder newHolder(String name, long openingMinor) {
        UUID id = UUID.randomUUID();
        String suffix = id.toString().substring(0, 8);
        String document = String.format("%011d", Math.floorMod(id.getMostSignificantBits(), 100_000_000_000L));
        var ledger = new TestRestTemplate();
        JsonNode account = ledger.postForObject(ledgerUrl() + "/accounts", Map.of(
                "code", "test:holder:" + id, "name", name + " - wallet", "type", "LIABILITY", "currency", "BRL"), JsonNode.class);
        UUID accountId = UUID.fromString(account.get("id").asText());
        jdbc.sql("""
                        INSERT INTO holder (id, name, document, ledger_account_id, password_hash)
                        VALUES (:id, :name, :document, :account, :hash)
                        """)
                .param("id", id).param("name", name).param("document", document)
                .param("account", accountId).param("hash", PASSWORD_HASH)
                .update();
        String email = "holder-" + suffix + "@example.com";
        String randomKey = UUID.randomUUID().toString();
        addKey(email, "EMAIL", id);
        addKey(randomKey, "RANDOM", id);
        if (openingMinor > 0) {
            deposit(accountId, openingMinor);
        }
        return new TestHolder(id, name, document, accountId, email, randomKey);
    }

    protected void addKey(String key, String type, UUID holderId) {
        jdbc.sql("INSERT INTO pix_key (key, type, holder_id) VALUES (:key, :type, :holder)")
                .param("key", key).param("type", type).param("holder", holderId)
                .update();
    }

    /** Money into a holder's wallet from sandbox cash, the way the seed opens Ana's. */
    protected static void deposit(UUID accountId, long amountMinor) {
        var headers = new HttpHeaders();
        headers.set("Idempotency-Key", "test:deposit:" + UUID.randomUUID());
        var body = Map.of("description", "Sample opening deposit", "postings", java.util.List.of(
                Map.of("accountId", SANDBOX_CASH, "direction", "DEBIT", "amountMinor", amountMinor, "currency", "BRL"),
                Map.of("accountId", accountId, "direction", "CREDIT", "amountMinor", amountMinor, "currency", "BRL")));
        var response = new TestRestTemplate().postForEntity(ledgerUrl() + "/journal-entries", new HttpEntity<>(body, headers), JsonNode.class);
        if (!response.getStatusCode().is2xxSuccessful()) {
            throw new IllegalStateException("deposit failed: " + response.getBody());
        }
    }

    public static long ledgerBalance(UUID accountId) {
        return new TestRestTemplate().getForObject(ledgerUrl() + "/accounts/" + accountId, JsonNode.class)
                .get("balanceMinor").asLong();
    }

    protected String signIn(String document) {
        var response = api().signIn(document, PASSWORD);
        if (response.getStatusCode().value() != 201) {
            throw new IllegalStateException("sign-in failed: " + response.getStatusCode() + " " + response.getBody());
        }
        return response.getBody().get("token").asText();
    }

    protected WalletApi as(String document) {
        return new WalletApi(http, signIn(document));
    }

    protected WalletApi as(TestHolder holder) {
        return as(holder.document());
    }
}
