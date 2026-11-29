package dev.vintem.ledger.entry;

import static org.assertj.core.api.Assertions.assertThat;

import dev.vintem.ledger.PostgresTestBase;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Checks the whole ledger after every other test class has written into the shared database
 * (classes without {@code @Order} run first, see junit-platform.properties).
 */
@Order(Integer.MAX_VALUE)
class LedgerInvariantTest extends PostgresTestBase {

    @Autowired
    JdbcClient jdbc;

    @Test
    void debitsEqualCreditsPerCurrency() {
        var unbalanced = jdbc.sql("""
                        SELECT currency FROM posting GROUP BY currency
                        HAVING sum(CASE direction WHEN 'DEBIT' THEN amount_minor ELSE -amount_minor END) <> 0
                        """)
                .query(String.class)
                .list();

        assertThat(unbalanced).isEmpty();
    }

    @Test
    void everyBalanceEqualsTheReplayOfItsPostings() {
        var drifted = jdbc.sql("""
                        SELECT a.code FROM account a
                        LEFT JOIN posting p ON p.account_id = a.id
                        GROUP BY a.id, a.code, a.balance_minor, a.type
                        HAVING a.balance_minor <> coalesce(sum(
                            CASE WHEN (p.direction = 'DEBIT') = (a.type IN ('ASSET', 'EXPENSE'))
                                 THEN p.amount_minor ELSE -p.amount_minor END), 0)
                        """)
                .query(String.class)
                .list();

        assertThat(drifted).isEmpty();
    }

    @Test
    void lastPostingOfEachAccountCarriesItsCurrentBalance() {
        var mismatched = jdbc.sql("""
                        SELECT a.code FROM account a
                        JOIN LATERAL (SELECT balance_after_minor FROM posting p
                                      WHERE p.account_id = a.id ORDER BY seq DESC LIMIT 1) last ON true
                        WHERE last.balance_after_minor <> a.balance_minor
                        """)
                .query(String.class)
                .list();

        assertThat(mismatched).isEmpty();
    }
}
