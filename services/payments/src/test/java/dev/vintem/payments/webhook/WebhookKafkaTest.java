package dev.vintem.payments.webhook;

import static dev.vintem.payments.webhook.WebhookTestSupport.deliveries;
import static dev.vintem.payments.webhook.WebhookTestSupport.endpoint;
import static org.assertj.core.api.Assertions.assertThat;

import dev.vintem.payments.PaymentsApi;
import dev.vintem.payments.PaymentsTestBase;
import dev.vintem.payments.TestMerchants;
import io.github.heitorschleder.reliability.outbox.OutboxRelay;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestPropertySource;

/** The real path: outbox → Kafka → listener → delivery row. */
@TestPropertySource(properties = "vintem.payments.webhooks.listener.enabled=true")
class WebhookKafkaTest extends PaymentsTestBase {

    @Autowired
    TestRestTemplate http;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    OutboxRelay relay;

    @Test
    void aPublishedEventBecomesAPendingDelivery() throws InterruptedException {
        var api = new PaymentsApi(http, TestMerchants.create(http).apiKey());
        UUID endpoint = endpoint(api, "https://shop.invalid/hooks").getKey();
        api.authorize(1000);

        while (relay.publishBatch() > 0) {
            // drain events queued by earlier tests too
        }

        Instant deadline = Instant.now().plus(Duration.ofSeconds(20));
        while (deliveries(jdbc, endpoint) == 0 && Instant.now().isBefore(deadline)) {
            Thread.sleep(200);
        }
        String type = jdbc.sql("SELECT event_type FROM webhook_delivery WHERE endpoint_id = :id AND status = 'PENDING'")
                .param("id", endpoint)
                .query(String.class)
                .single();
        assertThat(type).isEqualTo("payment.authorized");
    }
}
