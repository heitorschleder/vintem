package dev.vintem.payments.merchant;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Records when a key was last used, at most once a minute so reads do not turn into a write each. */
@Component
public class ApiKeyUsage {

    private static final Duration GRANULARITY = Duration.ofMinutes(1);

    private final JdbcClient jdbc;
    private final Clock clock;

    public ApiKeyUsage(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    void touch(String secretHash) {
        var now = clock.instant();
        jdbc.sql("""
                        UPDATE api_key SET last_used_at = :now
                        WHERE secret_hash = :hash AND (last_used_at IS NULL OR last_used_at < :stale)
                        """)
                .param("now", Timestamp.from(now))
                .param("stale", Timestamp.from(now.minus(GRANULARITY)))
                .param("hash", secretHash)
                .update();
    }
}
