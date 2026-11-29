package dev.vintem.payments.webhook;

import static dev.vintem.payments.webhook.WebhookTestSupport.deliveries;
import static dev.vintem.payments.webhook.WebhookTestSupport.endpoint;
import static dev.vintem.payments.webhook.WebhookTestSupport.firstEventPayload;
import static org.assertj.core.api.Assertions.assertThat;

import dev.vintem.payments.PaymentsApi;
import dev.vintem.payments.PaymentsTestBase;
import dev.vintem.payments.TestMerchants;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;

class WebhookFanoutTest extends PaymentsTestBase {

    @Autowired
    TestRestTemplate http;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    WebhookFanout fanout;

    @Test
    void oneDeliveryPerEnabledEndpointAndNoneTheSecondTime() throws Exception {
        var api = new PaymentsApi(http, TestMerchants.create(http).apiKey());
        UUID first = endpoint(api, "https://shop.example/a").getKey();
        UUID second = endpoint(api, "https://shop.example/b").getKey();
        UUID deleted = endpoint(api, "https://shop.example/c").getKey();
        api.delete("/webhook-endpoints/" + deleted);
        String payload = firstEventPayload(jdbc, api.authorize(1000));

        assertThat(fanout.accept(payload)).isEqualTo(2);
        assertThat(fanout.accept(payload)).isZero();

        assertThat(deliveries(jdbc, first)).isEqualTo(1);
        assertThat(deliveries(jdbc, second)).isEqualTo(1);
        assertThat(deliveries(jdbc, deleted)).isZero();
        var row = jdbc.sql("SELECT status, event_type, attempts, payload::text AS payload FROM webhook_delivery WHERE endpoint_id = :id")
                .param("id", first)
                .query((rs, n) -> new String[] {rs.getString("status"), rs.getString("event_type"), rs.getString("attempts"),
                        rs.getString("payload")})
                .single();
        assertThat(row[0]).isEqualTo("PENDING");
        assertThat(row[1]).isEqualTo("payment.authorized");
        assertThat(row[2]).isEqualTo("0");
        assertThat(row[3]).contains("\"type\": \"payment.authorized\"");
    }

    @Test
    void eventsOfOtherMerchantsCreateNoDeliveries() throws Exception {
        var api = new PaymentsApi(http, TestMerchants.create(http).apiKey());
        UUID endpoint = endpoint(api, "https://shop.example/a").getKey();
        String foreignPayload = firstEventPayload(jdbc, new PaymentsApi(http).authorize(1000));

        fanout.accept(foreignPayload);

        assertThat(deliveries(jdbc, endpoint)).isZero();
    }
}
