package dev.vintem.payments.outbox;

import static org.assertj.core.api.Assertions.assertThat;

import dev.vintem.payments.PaymentsTestBase;
import io.github.heitorschleder.reliability.outbox.OutboxRelay;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestPropertySource;

// Own topic: these placeholder events would otherwise reach the webhook consumers of other test classes.
@TestPropertySource(properties = "vintem.payments.topic=vintem.payments.drain-test")
class OutboxRelayDrainTest extends PaymentsTestBase {

    @Autowired
    OutboxRelay relay;

    @Autowired
    JdbcClient jdbc;

    /** Found by the load test: one batch per tick capped publishing at about 200 events/s. */
    @Test
    void oneRunDrainsABacklogLargerThanABatch() {
        UUID payment = UUID.randomUUID();
        jdbc.sql("""
                        INSERT INTO outbox_message (message_id, topic, message_key, type, payload)
                        SELECT gen_random_uuid(), 'vintem.payments.drain-test', :payment, 'payment.backlog', '{}'
                        FROM generate_series(1, 250)
                        """)
                .param("payment", payment.toString())
                .update();

        relay.drain();

        assertThat(jdbc.sql("SELECT count(*) FROM outbox_message WHERE published_at IS NULL").query(Long.class).single())
                .isZero();
    }
}
