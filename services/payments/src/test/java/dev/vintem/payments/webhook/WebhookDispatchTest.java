package dev.vintem.payments.webhook;

import static dev.vintem.payments.webhook.WebhookTestSupport.endpoint;
import static dev.vintem.payments.webhook.WebhookTestSupport.firstEventPayload;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.vintem.payments.MutableClock;
import dev.vintem.payments.PaymentsApi;
import dev.vintem.payments.PaymentsTestBase;
import dev.vintem.payments.TestMerchants;
import java.net.ServerSocket;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;

class WebhookDispatchTest extends PaymentsTestBase {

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

    @Autowired
    ObjectMapper json;

    @Autowired
    WebhookDeliveryRepository deliveries;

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
        clock.reset();
    }

    @Test
    void aSuccessfulDeliveryIsSignedAndSentOnce() throws Exception {
        String secret = endpoint(api, receiver.url()).getValue();
        String payload = firstEventPayload(jdbc, api.authorize(1000));
        fanout.accept(payload);

        assertThat(dispatcher.dispatchDue()).isEqualTo(1);

        assertThat(receiver.requests()).hasSize(1);
        var request = receiver.requests().getFirst();
        String eventId = json.readTree(payload).get("id").asText();
        assertThat(request.header("webhook-id")).isEqualTo(eventId);
        assertThat(json.readTree(request.body())).isEqualTo(json.readTree(payload));
        assertThat(request.header("content-type")).isEqualTo("application/json");
        assertThat(WebhookSignature.verify(secret, eventId, request.header("webhook-timestamp"),
                request.header("webhook-signature"), request.body(), Instant.now())).isTrue();
        assertThat(delivery(eventId).status()).isEqualTo("SUCCEEDED");
        assertThat(attempts(eventId)).containsExactly(200);
        assertThat(dispatcher.dispatchDue()).isZero();
    }

    @Test
    void aFailedAttemptIsRetriedAfterTheBackoff() throws Exception {
        receiver.respond(200, 500);
        endpoint(api, receiver.url());
        String eventId = queueEvent();

        dispatcher.dispatchDue();

        Row afterFirst = delivery(eventId);
        assertThat(afterFirst.status()).isEqualTo("PENDING");
        assertThat(afterFirst.attempts()).isEqualTo(1);
        assertThat(afterFirst.lastResponseStatus()).isEqualTo(500);
        assertThat(Duration.between(clock.instant(), afterFirst.nextAttemptAt()))
                .isBetween(Duration.ofSeconds(11), Duration.ofSeconds(18));

        dispatcher.dispatchDue();
        assertThat(receiver.requests()).hasSize(1);

        clock.advance(Duration.ofSeconds(20));
        dispatcher.dispatchDue();
        assertThat(delivery(eventId).status()).isEqualTo("SUCCEEDED");
        assertThat(attempts(eventId)).containsExactly(500, 200);
        assertThat(receiver.requests().get(0).header("webhook-id")).isEqualTo(receiver.requests().get(1).header("webhook-id"));
    }

    @Test
    void aDeliveryFailsForGoodAfterEightAttempts() throws Exception {
        receiver.respond(503);
        endpoint(api, receiver.url());
        String eventId = queueEvent();

        for (int i = 0; i < 10; i++) {
            dispatcher.dispatchDue();
            clock.advance(Duration.ofHours(2));
        }

        Row row = delivery(eventId);
        assertThat(row.status()).isEqualTo("FAILED");
        assertThat(row.attempts()).isEqualTo(8);
        assertThat(row.lastResponseStatus()).isEqualTo(503);
        assertThat(receiver.requests()).hasSize(8);
    }

    @Test
    void anUnreachableReceiverIsAnAttemptWithAnError() throws Exception {
        int closedPort;
        try (var socket = new ServerSocket(0)) {
            closedPort = socket.getLocalPort();
        }
        endpoint(api, "http://127.0.0.1:" + closedPort + "/hooks");
        String eventId = queueEvent();

        dispatcher.dispatchDue();

        Row row = delivery(eventId);
        assertThat(row.status()).isEqualTo("PENDING");
        assertThat(row.lastResponseStatus()).isNull();
        assertThat(row.lastError()).startsWith("connection failed: ConnectException")
                .doesNotContain("java.net").doesNotContain("null");
        String attemptError = jdbc.sql("""
                        SELECT a.error FROM webhook_attempt a JOIN webhook_delivery d ON d.id = a.delivery_id
                        WHERE d.event_id = :id
                        """)
                .param("id", UUID.fromString(eventId)).query(String.class).single();
        assertThat(attemptError).isEqualTo(row.lastError());
    }

    @Test
    void aBatchIsSentOldestFirst() throws Exception {
        endpoint(api, receiver.url());
        UUID paymentId = api.authorize(1000);
        List<String> payloads = eventPayloads(paymentId);
        fanout.accept(payloads.get(0));
        assertThat(api.post("/payments/" + paymentId + "/capture", PaymentsApi.key(), null).getStatusCode().is2xxSuccessful()).isTrue();
        payloads = eventPayloads(paymentId);
        fanout.accept(payloads.get(1));

        assertThat(dispatcher.dispatchDue()).isEqualTo(2);

        List<String> types = receiver.requests().stream().map(r -> {
            try {
                return json.readTree(r.body()).get("type").asText();
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }).toList();
        assertThat(types).containsExactly("payment.authorized", "payment.captured");
    }

    @Test
    void aFullBatchKeepsTheQueueOrder() throws Exception {
        // The claim de-duplicates ids through a hash, so without an explicit sort a batch of five
        // comes back in the order of their UUID hashes: right by chance once in 120 runs.
        endpoint(api, receiver.url());
        List<String> queued = new java.util.ArrayList<>();
        for (int i = 0; i < 5; i++) {
            queued.add(queueEvent());
        }

        assertThat(dispatcher.dispatchDue()).isEqualTo(5);

        assertThat(receiver.requests().stream().map(r -> r.header("webhook-id")).toList()).isEqualTo(queued);
    }

    @Test
    void twoDispatchersNeverSendTheSameDeliveryTwice() throws Exception {
        endpoint(api, receiver.url());
        for (int i = 0; i < 10; i++) {
            queueEvent();
        }
        var start = new CountDownLatch(1);

        List<CompletableFuture<Integer>> runs = List.of(1, 2).stream()
                .map(n -> CompletableFuture.supplyAsync(() -> {
                    try {
                        start.await();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    return dispatcher.dispatchDue();
                }))
                .toList();
        start.countDown();
        int sent = runs.stream().mapToInt(CompletableFuture::join).sum();

        assertThat(sent).isEqualTo(10);
        assertThat(receiver.requests()).hasSize(10);
        assertThat(receiver.requests().stream().map(r -> r.header("webhook-id")).distinct()).hasSize(10);
    }

    @Test
    void aReceiverThatNeverFinishesItsResponseIsCutOffAtTheRequestTimeout() throws Exception {
        receiver.stallAfterHeaders();
        endpoint(api, receiver.url());
        String eventId = queueEvent();

        long started = System.nanoTime();
        dispatcher.dispatchDue();
        Duration took = Duration.ofNanos(System.nanoTime() - started);

        assertThat(took).isLessThan(Duration.ofSeconds(10));
        Row row = delivery(eventId);
        assertThat(row.status()).isEqualTo("PENDING");
        assertThat(row.lastError()).contains("timed out");
    }

    @Test
    void aResultFromAnExpiredClaimDoesNotOverwriteTheNewerClaim() throws Exception {
        endpoint(api, receiver.url());
        String eventId = queueEvent();
        // A first dispatcher claims the delivery and then stalls past its lease...
        WebhookDelivery stale = deliveries.claimDue(clock.instant(), Duration.ofSeconds(30), 20).getFirst();
        clock.advance(Duration.ofSeconds(31));
        // ...so a second one claims it again and is still sending.
        WebhookDelivery fresh = deliveries.claimDue(clock.instant(), Duration.ofSeconds(30), 20).getFirst();
        assertThat(fresh.id()).isEqualTo(stale.id());

        // The first dispatcher's late failure must not end the delivery the second one is working on.
        deliveries.fail(stale.id(), stale.attempts(), 500, "late", clock.instant());
        deliveries.retryAt(stale.id(), stale.attempts(), 500, "late", clock.instant().plusSeconds(15));

        Row inFlight = delivery(eventId);
        assertThat(inFlight.status()).isEqualTo("PENDING");
        assertThat(inFlight.lastError()).isNull();
        assertThat(inFlight.nextAttemptAt()).isAfter(clock.instant().plusSeconds(25));

        deliveries.succeed(fresh.id(), fresh.attempts(), 200, clock.instant());
        assertThat(delivery(eventId).status()).isEqualTo("SUCCEEDED");
    }

    /** Authorizes a payment and fans out its first event; returns the event id. */
    private String queueEvent() throws Exception {
        String payload = firstEventPayload(jdbc, api.authorize(1000));
        fanout.accept(payload);
        return json.readTree(payload).get("id").asText();
    }

    private List<String> eventPayloads(UUID paymentId) {
        return jdbc.sql("SELECT payload::text FROM outbox_message WHERE message_key = CAST(:id AS text) ORDER BY id")
                .param("id", paymentId)
                .query(String.class)
                .list();
    }

    record Row(String status, int attempts, Integer lastResponseStatus, String lastError, Instant nextAttemptAt) {}

    private Row delivery(String eventId) {
        return jdbc.sql("SELECT * FROM webhook_delivery WHERE event_id = :id")
                .param("id", UUID.fromString(eventId))
                .query((rs, n) -> new Row(rs.getString("status"), rs.getInt("attempts"),
                        (Integer) rs.getObject("last_response_status"), rs.getString("last_error"),
                        rs.getTimestamp("next_attempt_at").toInstant()))
                .single();
    }

    private List<Integer> attempts(String eventId) {
        return jdbc.sql("""
                        SELECT a.response_status FROM webhook_attempt a JOIN webhook_delivery d ON d.id = a.delivery_id
                        WHERE d.event_id = :id ORDER BY a.id
                        """)
                .param("id", UUID.fromString(eventId))
                .query((rs, n) -> (Integer) rs.getObject("response_status"))
                .list();
    }
}
