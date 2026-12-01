package dev.vintem.payments.outbox;

import static dev.vintem.payments.PaymentsApi.key;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.vintem.payments.PaymentsApi;
import dev.vintem.payments.PaymentsTestBase;
import io.github.heitorschleder.reliability.outbox.OutboxRelay;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;

class OutboxKafkaTest extends PaymentsTestBase {

    @Autowired
    TestRestTemplate http;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    OutboxRelay relay;

    @Autowired
    ObjectMapper json;

    @Test
    void stateChangesArePublishedInOrderKeyedByPayment() throws Exception {
        var api = new PaymentsApi(http);
        UUID id = api.authorize(1300);
        api.post("/payments/" + id + "/capture", key(), null);

        while (relay.publishBatch() > 0) {
            // drain everything queued by earlier tests too
        }

        List<ConsumerRecord<String, String>> records = recordsFor(id, 2);
        assertThat(records).extracting(r -> json.readTree(r.value()).get("type").asText())
                .containsExactly("payment.authorized", "payment.captured");
        ConsumerRecord<String, String> captured = records.get(1);
        JsonNode event = json.readTree(captured.value());
        assertThat(event.get("payment").get("status").asText()).isEqualTo("CAPTURED");
        assertThat(new String(captured.headers().lastHeader("event-id").value(), StandardCharsets.UTF_8))
                .isEqualTo(event.get("id").asText());
        assertThat(new String(captured.headers().lastHeader("event-type").value(), StandardCharsets.UTF_8))
                .isEqualTo("payment.captured");
        assertThat(jdbc.sql("SELECT count(*) FROM outbox_message WHERE message_key = CAST(:id AS text) AND published_at IS NULL")
                .param("id", id).query(Long.class).single()).isZero();
    }

    private List<ConsumerRecord<String, String>> recordsFor(UUID paymentId, int expected) {
        var config = Map.<String, Object>of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "test-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        List<ConsumerRecord<String, String>> found = new ArrayList<>();
        try (var consumer = new KafkaConsumer<>(config, new StringDeserializer(), new StringDeserializer())) {
            consumer.subscribe(List.of("vintem.payments.v1"));
            Instant deadline = Instant.now().plusSeconds(20);
            while (found.size() < expected && Instant.now().isBefore(deadline)) {
                for (var record : consumer.poll(Duration.ofMillis(500))) {
                    if (record.key().equals(paymentId.toString())) {
                        found.add(record);
                    }
                }
            }
        }
        return found;
    }
}
