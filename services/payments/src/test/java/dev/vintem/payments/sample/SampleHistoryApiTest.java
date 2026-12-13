package dev.vintem.payments.sample;

import static dev.vintem.payments.PaymentsApi.problem;
import static dev.vintem.payments.PaymentsApi.problemType;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import dev.vintem.payments.MutableClock;
import dev.vintem.payments.PaymentsApi;
import dev.vintem.payments.PaymentsTestBase;
import dev.vintem.payments.TestMerchants;
import dev.vintem.payments.TestMerchants.TestMerchant;
import dev.vintem.payments.ledger.LedgerBalances;
import dev.vintem.payments.merchant.MerchantRepository;
import dev.vintem.payments.payment.LedgerOutageTest;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

/** The sandbox's sample history (ADR 0024): consistent with the ledger, seeded, one per merchant. */
@Import(LedgerOutageTest.Outage.class)
class SampleHistoryApiTest extends PaymentsTestBase {

    static final ZoneId ZONE = ZoneId.of("America/Sao_Paulo");

    @Autowired
    TestRestTemplate http;

    @Autowired
    MutableClock clock;

    TestMerchant merchant;
    PaymentsApi api;

    @BeforeEach
    void setUp() {
        clock.reset();
        merchant = TestMerchants.create(http);
        api = new PaymentsApi(http, merchant.apiKey());
    }

    @AfterEach
    void ledgerBack() {
        LedgerOutageTest.ledgerUp();
    }

    ResponseEntity<JsonNode> create(PaymentsApi as, Map<String, Object> body) {
        return as.post("/sample-history", null, body);
    }

    /** Net money received over the history and today, from the report. */
    long reportedNet(PaymentsApi as, JsonNode history, long[] paymentCount) {
        Instant from = LocalDate.parse(history.get("firstDay").asText()).atStartOfDay(ZONE).toInstant();
        Instant to = LocalDate.now(ZONE).plusDays(1).atStartOfDay(ZONE).toInstant();
        JsonNode report = as.get("/payments/report?from=" + from + "&to=" + to).getBody();
        long net = 0;
        for (JsonNode day : report.get("days")) {
            net += day.get("volumeMinor").asLong() - day.get("refundedMinor").asLong();
            paymentCount[0] += day.get("paymentCount").asLong();
        }
        return net;
    }

    @Test
    void reportTotalsEqualTheLedger() {
        var response = create(api, Map.of("seed", 42, "days", 12));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        JsonNode history = response.getBody();
        assertThat(history.get("seed").asLong()).isEqualTo(42);
        assertThat(history.get("days").asInt()).isEqualTo(12);
        assertThat(LocalDate.parse(history.get("lastDay").asText())).isEqualTo(LocalDate.now(ZONE).minusDays(1));
        assertThat(LocalDate.parse(history.get("firstDay").asText())).isEqualTo(LocalDate.now(ZONE).minusDays(12));
        long[] count = {0};
        long net = reportedNet(api, history, count);
        assertThat(net).isPositive().isEqualTo(LedgerBalances.of(merchant.ledgerAccountId()));
        assertThat(count[0]).isEqualTo(history.get("payments").asLong());
    }

    @Test
    void ledgerStatementIsInDateOrder() {
        create(api, Map.of("seed", 7, "days", 5));

        JsonNode items = new TestRestTemplate()
                .getForObject(ledgerUrl() + "/accounts/" + merchant.ledgerAccountId() + "/postings?limit=100", JsonNode.class)
                .get("items");
        assertThat(items.size()).isGreaterThan(10);
        Instant previous = Instant.MAX;
        for (JsonNode line : items) {
            Instant at = Instant.parse(line.get("createdAt").asText());
            assertThat(at).isBeforeOrEqualTo(previous);
            previous = at;
        }
        assertThat(previous).isBefore(LocalDate.now(ZONE).minusDays(4).atStartOfDay(ZONE).toInstant());
    }

    @Test
    void twoRunsDiffer() {
        var other = new PaymentsApi(http, TestMerchants.create(http).apiKey());

        JsonNode first = create(api, Map.of("days", 3)).getBody();
        JsonNode second = create(other, Map.of("days", 3)).getBody();

        assertThat(first.get("seed").asLong()).isNotEqualTo(second.get("seed").asLong());
        assertThat(reportedNet(api, first, new long[1])).isNotEqualTo(reportedNet(other, second, new long[1]));
    }

    @Test
    void secondCallReturnsTheExistingHistory() {
        JsonNode first = create(api, Map.of("seed", 9, "days", 3)).getBody();
        long balance = LedgerBalances.of(merchant.ledgerAccountId());

        var again = create(api, Map.of());

        assertThat(again.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(again.getBody()).isEqualTo(first);
        assertThat(LedgerBalances.of(merchant.ledgerAccountId())).isEqualTo(balance);
        assertThat(api.get("/sample-history").getBody()).isEqualTo(first);
    }

    @Test
    void merchantWithPaymentsGets409() {
        PaymentsApi.expect2xx(api.post("/payments/pix", PaymentsApi.key(), PaymentsApi.pixRequest(1500)));

        var response = create(api, Map.of("days", 3));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(problemType(response)).isEqualTo(problem("sample-history-unavailable"));
        assertThat(api.get("/sample-history").getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void rejectsDaysOutsideOneToNinety() {
        assertThat(create(api, Map.of("days", 0)).getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(create(api, Map.of("days", 91)).getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
    }

    @Test
    void resumesAfterLedgerOutage() {
        LedgerOutageTest.downAfter(15);

        var down = create(api, Map.of("seed", 77, "days", 6));

        assertThat(down.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(api.get("/sample-history").getBody().get("complete").asBoolean()).isFalse();

        LedgerOutageTest.ledgerUp();
        var resumed = create(api, Map.of());

        assertThat(resumed.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(resumed.getBody().get("seed").asLong()).isEqualTo(77);
        assertThat(resumed.getBody().get("complete").asBoolean()).isTrue();
        long[] count = {0};
        assertThat(reportedNet(api, resumed.getBody(), count)).isEqualTo(LedgerBalances.of(merchant.ledgerAccountId()));
        assertThat(count[0]).isEqualTo(resumed.getBody().get("payments").asLong());
    }

    @Test
    void merchantViewShowsSampleData() {
        assertThat(api.get("/merchant").getBody().get("sampleData").isNull()).isTrue();
        JsonNode history = create(api, Map.of("seed", 5, "days", 2)).getBody();

        JsonNode sample = api.get("/merchant").getBody().get("sampleData");

        assertThat(sample.get("seed").asLong()).isEqualTo(5);
        assertThat(sample.get("firstDay").asText()).isEqualTo(history.get("firstDay").asText());
        assertThat(sample.get("lastDay").asText()).isEqualTo(history.get("lastDay").asText());
    }

    @Autowired
    SampleHistoryService service;

    @Autowired
    MerchantRepository merchants;

    @Test
    void startupWritesOnceAndARestartChangesNothing() {
        var startup = new SampleHistoryStartup(service, merchants,
                new SampleHistoryProperties(true, merchant.id(), 31L, ZONE));

        startup.run(null);
        JsonNode first = api.get("/sample-history").getBody();
        long balance = LedgerBalances.of(merchant.ledgerAccountId());
        startup.run(null);

        assertThat(first.get("seed").asLong()).isEqualTo(31);
        assertThat(first.get("complete").asBoolean()).isTrue();
        assertThat(first.get("days").asInt()).isEqualTo(SampleHistoryPlan.daysFor(31));
        assertThat(api.get("/sample-history").getBody()).isEqualTo(first);
        assertThat(LedgerBalances.of(merchant.ledgerAccountId())).isEqualTo(balance);
    }

    @Test
    void generatedPaymentsAreListedAsSample() {
        create(api, Map.of("seed", 3, "days", 2));

        JsonNode page = api.get("/payments?limit=5").getBody().get("data");

        assertThat(page.size()).isEqualTo(5);
        page.forEach(p -> assertThat(p.get("description").asText()).endsWith("(sample)"));
        assertThat(api.get("/payments/" + page.get(0).get("id").asText() + "/operations").getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    void theSameSeedWorksForTwoMerchants() {
        var other = TestMerchants.create(http);
        var otherApi = new PaymentsApi(http, other.apiKey());

        JsonNode mine = create(api, Map.of("seed", 4242, "days", 3)).getBody();
        var theirs = create(otherApi, Map.of("seed", 4242, "days", 3));

        assertThat(theirs.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(theirs.getBody().get("complete").asBoolean()).isTrue();
        assertThat(reportedNet(otherApi, theirs.getBody(), new long[1])).isEqualTo(LedgerBalances.of(other.ledgerAccountId()))
                .isEqualTo(reportedNet(api, mine, new long[1]));
    }

    @Test
    void aLedgerDownFromTheStartLeavesTheWindowAlmostEmpty() {
        // Declines and expired Pix charges move no money; they are stored in date order with the rest, not up front.
        LedgerOutageTest.LEDGER_DOWN.set(true);

        assertThat(create(api, Map.of("seed", 77, "days", 30)).getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);

        assertThat(api.get("/payments?limit=10").getBody().get("data").size()).isLessThan(5);
    }

    @Test
    void aResumeAfterALivePaymentIsRefused() {
        LedgerOutageTest.downAfter(15);
        assertThat(create(api, Map.of("seed", 78, "days", 6)).getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        LedgerOutageTest.ledgerUp();
        PaymentsApi.expect2xx(api.post("/payments/pix", PaymentsApi.key(), PaymentsApi.pixRequest(1500)));

        var resumed = create(api, Map.of());

        // Writing older entries after a live one would put the merchant's statement out of date order.
        assertThat(resumed.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(problemType(resumed)).isEqualTo(problem("sample-history-unavailable"));
    }

    @Test
    void rejectsSeedsJavaScriptCannotReadExactly() {
        assertThat(create(api, Map.of("seed", 0)).getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(create(api, Map.of("seed", -5)).getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(create(api, Map.of("seed", 1L << 53)).getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(api.get("/sample-history").getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void readinessWaitsForTheStartupHistory() {
        // Compose's healthcheck reads readiness, which turns UP only after the startup runner has written the history.
        var readiness = http.getForEntity("/actuator/health/readiness", String.class);

        assertThat(readiness.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(readiness.getBody()).contains("UP");
    }
}
