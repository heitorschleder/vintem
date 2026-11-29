package dev.vintem.payments;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;

class PaymentsApplicationTest extends PaymentsTestBase {

    @Autowired
    JdbcClient jdbc;

    @Test
    void startsAgainstLedgerAndKafka() {
        Long payments = jdbc.sql("select count(*) from payment").query(Long.class).single();
        assertThat(payments).isNotNull();
        var merchant = new TestRestTemplate().getForEntity(ledgerUrl() + "/accounts/" + MERCHANT, String.class);
        assertThat(merchant.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(merchant.getBody()).contains("sample:merchant:padaria:wallet");
    }
}
