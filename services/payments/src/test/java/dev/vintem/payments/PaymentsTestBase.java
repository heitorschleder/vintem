package dev.vintem.payments;

import dev.vintem.ledger.LedgerApplication;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.UUID;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.kafka.KafkaContainer;

/**
 * Shared infrastructure for every payments integration test: one Postgres 16 with the {@code ledger}
 * and {@code payments} databases, one Kafka broker, and the real ledger service running in this JVM.
 * Background jobs are off; tests call the relay and the resumer directly.
 */
@SpringBootTest(
        classes = PaymentsApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                PaymentsApplication.CONFIG_NAME,
                "vintem.payments.scheduling.enabled=false",
                "vintem.payments.webhooks.listener.enabled=false",
                "vintem.payments.users.bcrypt-strength=4",
                "vintem.payments.admin-token=" + TestMerchants.ADMIN_TOKEN,
                "vintem.payments.wallet-rail.token=test-wallet-rail-token",
                // POST /sample-history for any test merchant; no startup merchant, so nothing is generated on start.
                "vintem.payments.sample-history.enabled=true",
                // Small export pages, so a few payments already take several queries.
                "vintem.payments.export.page-size=2",
                "spring.flyway.locations=classpath:db/payments,classpath:db/payments-seed",
                // Payment tests reuse a few sandbox cards; risk tests restore the real velocity limits.
                "vintem.payments.risk.velocity-max=1000",
                "vintem.payments.risk.declines-max=1000"})
@Import(PaymentsTestBase.TestClock.class)
public abstract class PaymentsTestBase {

    @TestConfiguration
    static class TestClock {
        @Bean
        @Primary
        MutableClock mutableClock() {
            return new MutableClock();
        }
    }

    /** Ledger wallet of the sample merchant (db/payments-seed). */
    public static final String MERCHANT = "00000000-0000-4000-8000-000000000007";
    public static final UUID SAMPLE_MERCHANT_ID = UUID.fromString("00000000-0000-4000-a000-000000000001");

    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine").withDatabaseName("ledger");
    protected static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:3.9.1");
    static final ConfigurableApplicationContext LEDGER;

    static {
        POSTGRES.start();
        KAFKA.start();
        try (var connection = DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())) {
            connection.createStatement().execute("CREATE DATABASE payments");
        } catch (SQLException e) {
            throw new IllegalStateException("could not create the payments database", e);
        }
        // Command-line arguments outrank the ledger's application.yml, default properties would not.
        LEDGER = new SpringApplicationBuilder(LedgerApplication.class).run(
                "--server.port=0",
                "--spring.datasource.url=" + POSTGRES.getJdbcUrl(),
                "--spring.datasource.username=" + POSTGRES.getUsername(),
                "--spring.datasource.password=" + POSTGRES.getPassword(),
                "--spring.flyway.locations=classpath:db/migration,classpath:db/seed",
                "--vintem.ledger.backdated-entries=true");
    }

    public static String ledgerUrl() {
        return "http://localhost:" + LEDGER.getEnvironment().getProperty("local.server.port");
    }

    @DynamicPropertySource
    static void infrastructure(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> POSTGRES.getJdbcUrl().replace("/ledger", "/payments"));
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
        registry.add("vintem.payments.ledger.base-url", PaymentsTestBase::ledgerUrl);
    }
}
