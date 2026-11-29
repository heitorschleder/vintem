package dev.vintem.ledger;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

class LedgerApplicationTest extends PostgresTestBase {

    @Autowired
    JdbcClient jdbc;

    @Test
    void contextLoadsAndMigrates() {
        Long postings = jdbc.sql("select count(*) from posting").query(Long.class).single();
        assertThat(postings).isNotNull();
        String version = jdbc.sql("select max(version) from flyway_schema_history").query(String.class).single();
        assertThat(version).isEqualTo("1");
    }
}
