package dev.vintem.payments.webhook;

import static dev.vintem.payments.webhook.WebhookTestSupport.endpoint;
import static dev.vintem.payments.webhook.WebhookTestSupport.firstEventPayload;
import static org.assertj.core.api.Assertions.assertThat;

import dev.vintem.payments.ObservabilityTestBase;
import dev.vintem.payments.PaymentsApi;
import dev.vintem.payments.TestMerchants;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.opentelemetry.sdk.trace.data.SpanData;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;

class WebhookObservabilityTest extends ObservabilityTestBase {

    @Autowired
    TestRestTemplate http;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    WebhookFanout fanout;

    @Autowired
    WebhookDispatcher dispatcher;

    @Autowired
    MeterRegistry registry;

    TestReceiver receiver;
    PaymentsApi api;

    @BeforeEach
    void setUp() throws Exception {
        // Deliveries left by other test classes would be sent too; this class owns the dispatcher.
        jdbc.sql("UPDATE webhook_delivery SET status = 'FAILED' WHERE status = 'PENDING'").update();
        receiver = new TestReceiver();
        api = new PaymentsApi(http, TestMerchants.create(http).apiKey());
    }

    @AfterEach
    void tearDown() {
        receiver.close();
    }

    @Test
    void attemptsAreTimedByResult() throws Exception {
        endpoint(api, receiver.url());
        receiver.respond(200, 500);
        fanout.accept(firstEventPayload(jdbc, api.authorize(1000)));
        fanout.accept(firstEventPayload(jdbc, api.authorize(1000)));
        long httpErrors = attempts("http_error");
        long successes = attempts("success");
        assertThat(registry.get("vintem.webhooks.backlog").gauge().value()).isEqualTo(2);

        assertThat(dispatcher.dispatchDue()).isEqualTo(2);

        assertThat(attempts("http_error")).isEqualTo(httpErrors + 1);
        assertThat(attempts("success")).isEqualTo(successes + 1);
        // The 500 is retried later, so it is still pending.
        assertThat(registry.get("vintem.webhooks.backlog").gauge().value()).isEqualTo(1);
    }

    @Test
    void aRefusedConnectionIsANetworkError() throws Exception {
        endpoint(api, "http://127.0.0.1:1/hooks");
        fanout.accept(firstEventPayload(jdbc, api.authorize(1000)));
        long before = attempts("network_error");

        dispatcher.dispatchDue();

        assertThat(attempts("network_error")).isEqualTo(before + 1);
    }

    @Test
    void eachSendIsASpanWithoutUrlOrSecret() throws Exception {
        String secret = endpoint(api, receiver.url() + "?token=abc").getValue();
        receiver.respond(204);
        fanout.accept(firstEventPayload(jdbc, api.authorize(1000)));

        dispatcher.dispatchDue();

        SpanData send = awaitSpan(s -> s.getName().equals("webhook.send") && "204".equals(attribute(s, "http.status_code")));
        assertThat(attribute(send, "webhook.event_type")).isEqualTo("payment.authorized");
        assertThat(attribute(send, "webhook.attempt")).isEqualTo("1");
        assertThat(send.getParentSpanContext().isValid()).isFalse();
        assertThat(send.getAttributes().asMap().values().toString())
                .doesNotContain("token=abc").doesNotContain(secret).doesNotContain("127.0.0.1");
    }

    private long attempts(String result) {
        Timer timer = registry.find("vintem.webhooks.attempts").tag("result", result).timer();
        return timer == null ? 0 : timer.count();
    }
}
