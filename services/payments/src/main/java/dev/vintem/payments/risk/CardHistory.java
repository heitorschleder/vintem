package dev.vintem.payments.risk;

import java.sql.Timestamp;
import java.time.Instant;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Past card payments by fingerprint, across all merchants: a card being tested on one shop is a
 * signal for every shop. Only counts leave this class, never another merchant's data.
 */
@Repository
class CardHistory {

    private final JdbcClient jdbc;

    CardHistory(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    int attemptsSince(String fingerprint, Instant since) {
        return jdbc.sql("SELECT count(*) FROM payment WHERE card_fingerprint = :fp AND created_at >= :since")
                .param("fp", fingerprint)
                .param("since", Timestamp.from(since))
                .query(Integer.class)
                .single();
    }

    /** Declines by the processor; declines by these rules are left out so a block can expire. */
    int processorDeclinesSince(String fingerprint, Instant since) {
        return jdbc.sql("""
                        SELECT count(*) FROM payment
                        WHERE card_fingerprint = :fp AND created_at >= :since
                          AND status = 'DECLINED' AND decline_reason <> 'risk_declined'
                        """)
                .param("fp", fingerprint)
                .param("since", Timestamp.from(since))
                .query(Integer.class)
                .single();
    }
}
