package dev.vintem.payments.outbox;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.vintem.payments.PaymentsTestBase;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * V9 turns {@code outbox_event} into the starter's {@code outbox_message} in place: an event queued before the
 * upgrade and not yet published must still go out, to the same topic, with the same {@code event-id}.
 */
class OutboxMigrationTest extends PaymentsTestBase {

    private static final String SCHEMA = "outbox_migration_test";

    @Autowired
    DataSource dataSource;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    ObjectMapper json;

    @Test
    void unpublishedEventsSurviveTheMoveToOutboxMessage() throws Exception {
        jdbc.sql("DROP SCHEMA IF EXISTS " + SCHEMA + " CASCADE").update();
        UUID eventId = UUID.randomUUID();
        UUID paymentId = UUID.randomUUID();
        migrate("8");
        jdbc.sql("INSERT INTO " + SCHEMA + ".outbox_event (event_id, aggregate_id, type, payload, trace_parent) "
                        + "VALUES (:eventId, :paymentId, 'payment.captured', CAST(:payload AS jsonb), NULL)")
                .param("eventId", eventId)
                .param("paymentId", paymentId)
                .param("payload", "{\"id\":\"" + eventId + "\",\"type\":\"payment.captured\"}")
                .update();

        migrate(null);

        var row = jdbc.sql("SELECT message_id, topic, message_key, type, payload, headers::text AS headers, "
                        + "published_at IS NULL AS pending FROM " + SCHEMA + ".outbox_message")
                .query((rs, n) -> Map.of(
                        "messageId", rs.getObject("message_id", UUID.class),
                        "topic", rs.getString("topic"),
                        "key", rs.getString("message_key"),
                        "type", rs.getString("type"),
                        "payload", rs.getString("payload"),
                        "headers", rs.getString("headers"),
                        "pending", rs.getBoolean("pending")))
                .single();
        assertThat(row).containsEntry("messageId", eventId)
                .containsEntry("topic", "vintem.payments.v1")
                .containsEntry("key", paymentId.toString())
                .containsEntry("type", "payment.captured")
                .containsEntry("pending", true);
        assertThat(json.readTree((String) row.get("payload")).get("id").asText()).isEqualTo(eventId.toString());
        assertThat(json.readTree((String) row.get("headers")).get("event-id").asText()).isEqualTo(eventId.toString());

        // The id sequence and the column defaults still work for rows the starter inserts.
        jdbc.sql("INSERT INTO " + SCHEMA + ".outbox_message (message_id, topic, type, payload) "
                        + "VALUES (gen_random_uuid(), 't', 'x', '{}')")
                .update();
        assertThat(jdbc.sql("SELECT count(*) FROM " + SCHEMA + ".outbox_message WHERE published_at IS NULL "
                + "AND attempts = 0 AND headers IS NOT NULL").query(Long.class).single()).isEqualTo(2);
        jdbc.sql("DROP SCHEMA " + SCHEMA + " CASCADE").update();
    }

    private void migrate(String target) {
        var config = Flyway.configure()
                .dataSource(dataSource)
                .schemas(SCHEMA)
                .locations("classpath:db/payments")
                .placeholders(Map.of("payments_topic", "vintem.payments.v1"));
        if (target != null) {
            config.target(target);
        }
        config.load().migrate();
    }
}
