package dev.vintem.payments.payment;

import static org.assertj.core.api.Assertions.assertThat;

import dev.vintem.payments.PaymentsApi;
import dev.vintem.payments.PaymentsTestBase;
import dev.vintem.payments.ledger.LedgerBalances;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;

class OperationRecoveryTest extends PaymentsTestBase {

    static final UUID MERCHANT_ID = UUID.fromString(MERCHANT);

    @Autowired
    TestRestTemplate http;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    OperationCompleter completer;

    @Autowired
    PendingOperationResumer resumer;

    @Test
    void operationAlreadyBeingPostedIsNotPostedASecondTime() {
        UUID paymentId = new PaymentsApi(http).authorize(500);
        UUID operationId = pendingOperation(paymentId, "CAPTURE", 500, Instant.now());
        long before = LedgerBalances.of(MERCHANT_ID);
        // Another completer holds the lease and is talking to the ledger right now.
        jdbc.sql("UPDATE payment_operation SET in_flight_until = now() + interval '30 seconds' WHERE id = :id")
                .param("id", operationId).update();

        completer.complete(operationId);

        assertThat(LedgerBalances.of(MERCHANT_ID)).isEqualTo(before);
        assertThat(status(operationId)).isEqualTo("PENDING");
    }

    @Test
    void operationTheLedgerRejectsFailsAndDoesNotBlockTheOthers() {
        // A payment whose merchant account does not exist in the ledger: the ledger answers 422 forever.
        UUID broken = UUID.randomUUID();
        Instant old = Instant.now().minus(Duration.ofHours(1));
        jdbc.sql("""
                        INSERT INTO payment (id, method, status, merchant_id, merchant_account_id, amount_minor, currency, description,
                                             card_last4, created_at, updated_at)
                        VALUES (:id, 'CARD', 'AUTHORIZED', :merchantId, :merchant, 100, 'BRL', 'broken', '1111', :at, :at)
                        """)
                .param("id", broken).param("merchantId", SAMPLE_MERCHANT_ID).param("merchant", UUID.randomUUID()).param("at", Timestamp.from(old)).update();
        UUID brokenOperation = pendingOperation(broken, "CAPTURE", 100, old);
        UUID healthy = new PaymentsApi(http).authorize(300);
        UUID healthyOperation = pendingOperation(healthy, "CAPTURE", 300, old.plusSeconds(1));
        long before = LedgerBalances.of(MERCHANT_ID);

        resumer.resumeDue(Duration.ZERO);

        assertThat(status(brokenOperation)).isEqualTo("FAILED");
        assertThat(status(healthyOperation)).isEqualTo("SUCCEEDED");
        assertThat(LedgerBalances.of(MERCHANT_ID)).isEqualTo(before + 300);
    }

    private UUID pendingOperation(UUID paymentId, String type, long amount, Instant createdAt) {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                        INSERT INTO payment_operation (id, payment_id, type, amount_minor, status, created_at)
                        VALUES (:id, :paymentId, :type, :amount, 'PENDING', :at)
                        """)
                .param("id", id).param("paymentId", paymentId).param("type", type).param("amount", amount)
                .param("at", Timestamp.from(createdAt)).update();
        return id;
    }

    private String status(UUID operationId) {
        return jdbc.sql("SELECT status FROM payment_operation WHERE id = :id").param("id", operationId).query(String.class).single();
    }
}
