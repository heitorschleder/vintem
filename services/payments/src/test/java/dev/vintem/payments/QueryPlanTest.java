package dev.vintem.payments;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Hot-path lookups must use an index. Found by the load test: finishing an operation scanned the
 * whole idempotency table, so every capture got slower as history grew. With sequential scans
 * disabled, Postgres still picks one only when no index can serve the query.
 */
class QueryPlanTest extends PaymentsTestBase {

    @Autowired
    JdbcClient jdbc;

    @Autowired
    TransactionTemplate tx;

    @Test
    void finishingAnOperationFindsItsIdempotencyRecordByIndex() {
        assertThat(plan("UPDATE idempotency_record SET status = 'DONE' WHERE operation_id = :id"))
                .doesNotContain("Seq Scan on idempotency_record");
    }

    @Test
    void releasingAnOperationFindsItsIdempotencyRecordByIndex() {
        assertThat(plan("DELETE FROM idempotency_record WHERE operation_id = :id"))
                .doesNotContain("Seq Scan on idempotency_record");
    }

    private String plan(String sql) {
        return tx.execute(status -> {
            jdbc.sql("SET LOCAL enable_seqscan = off").update();
            List<String> lines = jdbc.sql("EXPLAIN " + sql).param("id", UUID.randomUUID()).query(String.class).list();
            status.setRollbackOnly();
            return String.join("\n", lines);
        });
    }
}
