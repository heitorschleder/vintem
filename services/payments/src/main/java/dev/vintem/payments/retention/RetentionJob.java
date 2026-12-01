package dev.vintem.payments.retention;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Deletes finished idempotency records and published outbox rows past their retention (ADR 0017).
 * Records still {@code IN_PROGRESS} wait on a pending operation and are never deleted; neither are outbox
 * rows that were not published yet, whatever their age.
 */
@Component
public class RetentionJob {

    /** Rows deleted per table in one run. */
    public record Result(int idempotencyRecords, int outboxMessages) {}

    private static final Logger log = LoggerFactory.getLogger(RetentionJob.class);

    private static final String DELETE_IDEMPOTENCY = """
            DELETE FROM idempotency_record WHERE ctid IN (
                SELECT ctid FROM idempotency_record WHERE status = 'DONE' AND completed_at < :cutoff LIMIT :batch)
            """;
    private static final String DELETE_OUTBOX = """
            DELETE FROM outbox_message WHERE ctid IN (
                SELECT ctid FROM outbox_message WHERE published_at < :cutoff LIMIT :batch)
            """;

    private final JdbcClient jdbc;
    private final Clock clock;
    private final RetentionProperties properties;

    public RetentionJob(JdbcClient jdbc, Clock clock, RetentionProperties properties) {
        this.jdbc = jdbc;
        this.clock = clock;
        this.properties = properties;
    }

    @Scheduled(fixedDelayString = "${vintem.payments.retention.interval}")
    void run() {
        Result result = prune();
        if (result.idempotencyRecords() > 0 || result.outboxMessages() > 0) {
            log.info("retention deleted {} idempotency records and {} outbox messages",
                    result.idempotencyRecords(), result.outboxMessages());
        }
    }

    public Result prune() {
        Instant now = clock.instant();
        return new Result(
                deleteInBatches(DELETE_IDEMPOTENCY, now.minus(properties.idempotency())),
                deleteInBatches(DELETE_OUTBOX, now.minus(properties.outbox())));
    }

    /** Each batch commits on its own (no surrounding transaction), so locks are held for one batch only. */
    private int deleteInBatches(String sql, Instant cutoff) {
        int total = 0;
        int deleted;
        do {
            deleted = jdbc.sql(sql)
                    .param("cutoff", Timestamp.from(cutoff))
                    .param("batch", properties.batchSize())
                    .update();
            total += deleted;
        } while (deleted == properties.batchSize());
        return total;
    }
}
