package dev.vintem.payments.user;

import dev.vintem.payments.retention.RetentionProperties;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Deletes expired dashboard sessions and invites, and sign-in throttle rows that are unlocked and have had no
 * failure for a day, on the retention job's schedule and batch size (ADR 0017, ADR 0021).
 */
@Component
public class UserRetention {

    public record Result(int sessions, int invites, int throttleRows) {}

    private static final Logger log = LoggerFactory.getLogger(UserRetention.class);
    private static final Duration THROTTLE_IDLE = Duration.ofHours(24);

    private final JdbcClient jdbc;
    private final UserSignInThrottleRepository throttle;
    private final RetentionProperties properties;
    private final Clock clock;

    public UserRetention(JdbcClient jdbc, UserSignInThrottleRepository throttle, RetentionProperties properties, Clock clock) {
        this.jdbc = jdbc;
        this.throttle = throttle;
        this.properties = properties;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${vintem.payments.retention.interval}")
    void run() {
        Result result = prune();
        if (result.sessions() + result.invites() + result.throttleRows() > 0) {
            log.info("user retention deleted {} sessions, {} invites and {} sign-in throttle rows",
                    result.sessions(), result.invites(), result.throttleRows());
        }
    }

    public Result prune() {
        Instant now = clock.instant();
        int sessions = expired("user_session", now);
        int invites = expired("merchant_invite", now);
        int throttleRows = 0;
        int deleted;
        do {
            deleted = throttle.deleteIdle(now, now.minus(THROTTLE_IDLE), properties.batchSize());
            throttleRows += deleted;
        } while (deleted == properties.batchSize());
        return new Result(sessions, invites, throttleRows);
    }

    private int expired(String table, Instant now) {
        String sql = "DELETE FROM " + table + " WHERE id IN (SELECT id FROM " + table
                + " WHERE expires_at <= :now LIMIT :batch)";
        int total = 0;
        int deleted;
        do {
            deleted = jdbc.sql(sql).param("now", Timestamp.from(now)).param("batch", properties.batchSize()).update();
            total += deleted;
        } while (deleted == properties.batchSize());
        return total;
    }
}
