package dev.vintem.payments.webhook;

import static dev.vintem.payments.PaymentsApi.problem;
import static dev.vintem.payments.PaymentsApi.problemType;
import static dev.vintem.payments.webhook.WebhookTestSupport.endpoint;
import static dev.vintem.payments.webhook.WebhookTestSupport.firstEventPayload;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import dev.vintem.payments.MutableClock;
import dev.vintem.payments.PaymentsApi;
import dev.vintem.payments.PaymentsTestBase;
import dev.vintem.payments.TestMerchants;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;

class WebhookDeliveryApiTest extends PaymentsTestBase {

    @Autowired
    TestRestTemplate http;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    WebhookFanout fanout;

    @Autowired
    WebhookDispatcher dispatcher;

    @Autowired
    MutableClock clock;

    TestReceiver receiver;
    PaymentsApi api;

    @BeforeEach
    void setUp() throws Exception {
        jdbc.sql("UPDATE webhook_delivery SET status = 'FAILED' WHERE status = 'PENDING'").update();
        receiver = new TestReceiver();
        api = new PaymentsApi(http, TestMerchants.create(http).apiKey());
    }

    @AfterEach
    void tearDown() {
        receiver.close();
        clock.reset();
    }

    @Test
    void listsDeliveriesNewestFirstWithFilters() throws Exception {
        UUID ok = endpoint(api, receiver.url()).getKey();
        UUID other = endpoint(api, "https://shop.invalid/hooks").getKey();
        fanout.accept(firstEventPayload(jdbc, api.authorize(100)));
        clock.advance(Duration.ofSeconds(1));
        fanout.accept(firstEventPayload(jdbc, api.authorize(200)));
        jdbc.sql("UPDATE webhook_delivery SET status = 'FAILED' WHERE endpoint_id = :id").param("id", other).update();
        dispatcher.dispatchDue();

        JsonNode all = api.get("/webhook-deliveries").getBody().get("data");
        assertThat(all).hasSize(4);
        assertThat(all.get(0).get("payload").get("payment").get("amountMinor").asLong()).isEqualTo(200);
        assertThat(all.get(0).has("eventType")).isTrue();

        JsonNode byEndpoint = api.get("/webhook-deliveries?endpointId=" + ok).getBody().get("data");
        assertThat(byEndpoint).extracting(d -> d.get("status").asText()).containsExactly("SUCCEEDED", "SUCCEEDED");

        JsonNode failed = api.get("/webhook-deliveries?status=FAILED").getBody().get("data");
        assertThat(failed).extracting(d -> d.get("endpointId").asText()).containsExactly(other.toString(), other.toString());

        assertThat(api.get("/webhook-deliveries?status=LOST").getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(api.get("/webhook-deliveries?limit=101").getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(api.get("/webhook-deliveries?limit=1").getBody().get("data")).hasSize(1);
    }

    @Test
    void detailShowsEveryAttemptInOrder() throws Exception {
        receiver.respond(200, 500);
        endpoint(api, receiver.url());
        fanout.accept(firstEventPayload(jdbc, api.authorize(100)));
        dispatcher.dispatchDue();
        clock.advance(Duration.ofMinutes(1));
        dispatcher.dispatchDue();
        String id = api.get("/webhook-deliveries").getBody().get("data").get(0).get("id").asText();

        JsonNode detail = api.get("/webhook-deliveries/" + id).getBody();

        assertThat(detail.get("status").asText()).isEqualTo("SUCCEEDED");
        assertThat(detail.get("attempts")).hasSize(2);
        assertThat(detail.get("attempts").findValuesAsText("responseStatus")).containsExactly("500", "200");
        assertThat(detail.get("attempts").get(0).has("durationMs")).isTrue();
    }

    @Test
    void aFailedDeliveryCanBeRetriedByHand() throws Exception {
        endpoint(api, receiver.url());
        fanout.accept(firstEventPayload(jdbc, api.authorize(100)));
        String id = api.get("/webhook-deliveries").getBody().get("data").get(0).get("id").asText();
        jdbc.sql("UPDATE webhook_delivery SET status = 'FAILED', attempts = 8 WHERE id = :id").param("id", UUID.fromString(id)).update();

        var retry = api.post("/webhook-deliveries/" + id + "/retry", null, null);

        assertThat(retry.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        assertThat(retry.getBody().get("status").asText()).isEqualTo("PENDING");
        assertThat(dispatcher.dispatchDue()).isEqualTo(1);
        assertThat(receiver.requests()).hasSize(1);
        JsonNode after = api.get("/webhook-deliveries/" + id).getBody();
        assertThat(after.get("status").asText()).isEqualTo("SUCCEEDED");

        var again = api.post("/webhook-deliveries/" + id + "/retry", null, null);
        assertThat(again.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(problemType(again)).isEqualTo(problem("invalid-state"));
    }

    @Test
    void anotherMerchantsDeliveryIsNotFound() throws Exception {
        endpoint(api, receiver.url());
        fanout.accept(firstEventPayload(jdbc, api.authorize(100)));
        String id = api.get("/webhook-deliveries").getBody().get("data").get(0).get("id").asText();
        var other = new PaymentsApi(http, TestMerchants.create(http).apiKey());

        assertThat(problemType(other.get("/webhook-deliveries/" + id))).isEqualTo(problem("delivery-not-found"));
        assertThat(problemType(other.post("/webhook-deliveries/" + id + "/retry", null, null)))
                .isEqualTo(problem("delivery-not-found"));
        assertThat(other.get("/webhook-deliveries").getBody().get("data")).isEmpty();
    }
}
