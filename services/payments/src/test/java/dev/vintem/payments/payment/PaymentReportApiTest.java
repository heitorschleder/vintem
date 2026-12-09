package dev.vintem.payments.payment;

import static dev.vintem.payments.PaymentsApi.cardRequest;
import static dev.vintem.payments.PaymentsApi.key;
import static dev.vintem.payments.PaymentsApi.pixRequest;
import static dev.vintem.payments.PaymentsApi.problem;
import static dev.vintem.payments.PaymentsApi.problemType;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import dev.vintem.payments.MutableClock;
import dev.vintem.payments.PaymentsApi;
import dev.vintem.payments.PaymentsTestBase;
import dev.vintem.payments.TestMerchants;
import dev.vintem.payments.card.SandboxCards;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;

class PaymentReportApiTest extends PaymentsTestBase {

    private static final ZoneId SAO_PAULO = ZoneId.of("America/Sao_Paulo");

    @Autowired
    TestRestTemplate http;

    @Autowired
    MutableClock clock;

    private LocalDate today() {
        return LocalDate.ofInstant(clock.instant(), SAO_PAULO);
    }

    private static Instant startOf(LocalDate day) {
        return day.atStartOfDay(SAO_PAULO).toInstant();
    }

    /** Moves the clock forward to {@code time} on {@code day}, São Paulo time. */
    private void advanceTo(LocalDate day, LocalTime time) {
        Instant target = day.atTime(time).atZone(SAO_PAULO).toInstant();
        clock.advance(Duration.between(clock.instant(), target));
    }

    private JsonNode report(PaymentsApi api, Instant from, Instant to) {
        var response = api.get("/payments/report?from=" + from + "&to=" + to);
        assertThat(response.getStatusCode()).as(String.valueOf(response.getBody())).isEqualTo(HttpStatus.OK);
        return response.getBody();
    }

    @Test
    void groupsByTheMerchantsLocalDayAndFillsEmptyDays() {
        var api = new PaymentsApi(http, TestMerchants.create(http).apiKey());
        LocalDate first = today();
        api.captured(1000);
        // 22:30 in São Paulo is 01:30 UTC of the following day: it must still count on the local day.
        LocalDate second = first.plusDays(1);
        advanceTo(second, LocalTime.of(22, 30));
        UUID refunded = api.captured(500);
        PaymentsApi.expect2xx(api.post("/payments/" + refunded + "/refunds", key(), Map.of("amountMinor", 200)));

        JsonNode report = report(api, startOf(first), startOf(first.plusDays(3)));

        assertThat(report.get("timeZone").asText()).isEqualTo("America/Sao_Paulo");
        JsonNode days = report.get("days");
        assertThat(days).hasSize(3);
        assertThat(days.get(0).get("date").asText()).isEqualTo(first.toString());
        assertThat(days.get(0).get("paymentCount").asLong()).isEqualTo(1);
        assertThat(days.get(0).get("volumeMinor").asLong()).isEqualTo(1000);
        assertThat(days.get(0).get("refundedMinor").asLong()).isZero();
        assertThat(days.get(1).get("date").asText()).isEqualTo(second.toString());
        assertThat(days.get(1).get("paymentCount").asLong()).isEqualTo(1);
        assertThat(days.get(1).get("volumeMinor").asLong()).isEqualTo(500);
        assertThat(days.get(1).get("refundedMinor").asLong()).isEqualTo(200);
        assertThat(days.get(2).get("date").asText()).isEqualTo(first.plusDays(2).toString());
        for (String field : List.of("paymentCount", "volumeMinor", "refundedMinor")) {
            assertThat(days.get(2).get(field).asLong()).as(field).isZero();
        }
        assertThat(report.get("refunds").get("count").asLong()).isEqualTo(1);
        assertThat(report.get("refunds").get("amountMinor").asLong()).isEqualTo(200);
    }

    @Test
    void countsPaymentsWhenCreatedAndMoneyWhenItMoved() {
        var api = new PaymentsApi(http, TestMerchants.create(http).apiKey());
        LocalDate first = today();
        UUID authorized = api.authorize(3000);
        advanceTo(first.plusDays(1), LocalTime.of(10, 0));
        PaymentsApi.expect2xx(api.post("/payments/" + authorized + "/capture", key(), null));

        JsonNode days = report(api, startOf(first), startOf(first.plusDays(2))).get("days");

        assertThat(days.get(0).get("paymentCount").asLong()).isEqualTo(1);
        assertThat(days.get(0).get("volumeMinor").asLong()).isZero();
        assertThat(days.get(1).get("paymentCount").asLong()).isZero();
        assertThat(days.get(1).get("volumeMinor").asLong()).isEqualTo(3000);
    }

    @Test
    void splitsByMethodAndListsDeclineReasons() {
        var api = new PaymentsApi(http, TestMerchants.create(http).apiKey());
        var other = new PaymentsApi(http, TestMerchants.create(http).apiKey());
        Instant from = clock.instant().minus(Duration.ofHours(1));
        api.captured(1000);
        api.captured(2500);
        JsonNode charge = api.post("/payments/pix", key(), pixRequest(700)).getBody();
        PaymentsApi.expect2xx(api.post("/sandbox/pix/" + charge.get("pix").get("txid").asText() + "/pay", null, null));
        api.post("/payments/pix", key(), pixRequest(900));
        for (String card : List.of(SandboxCards.INSUFFICIENT_FUNDS, SandboxCards.INSUFFICIENT_FUNDS, SandboxCards.DO_NOT_HONOR)) {
            api.post("/payments/card", key(), cardRequest(1500, SandboxCards.fresh(card)));
        }
        other.captured(9900);

        JsonNode report = report(api, from, clock.instant().plus(Duration.ofHours(1)));

        JsonNode methods = report.get("methods");
        assertThat(methods).hasSize(2);
        assertThat(methods.get(0).get("method").asText()).isEqualTo("PIX");
        assertThat(methods.get(0).get("paymentCount").asLong()).isEqualTo(2);
        assertThat(methods.get(0).get("volumeMinor").asLong()).isEqualTo(700);
        assertThat(methods.get(1).get("method").asText()).isEqualTo("CARD");
        assertThat(methods.get(1).get("paymentCount").asLong()).isEqualTo(5);
        assertThat(methods.get(1).get("volumeMinor").asLong()).isEqualTo(3500);
        JsonNode cards = report.get("cards");
        assertThat(cards.get("approved").asLong()).isEqualTo(2);
        assertThat(cards.get("declined").asLong()).isEqualTo(3);
        List<String> reasons = new ArrayList<>();
        cards.get("declineReasons").forEach(r -> reasons.add(r.get("reason").asText() + ":" + r.get("count").asLong()));
        assertThat(reasons).containsExactly("insufficient_funds:2", "do_not_honor:1");
    }

    @Test
    void anEmptyWindowStillListsItsDaysAndBothMethods() {
        var api = new PaymentsApi(http, TestMerchants.create(http).apiKey());
        LocalDate day = today().plusDays(10);

        JsonNode report = report(api, startOf(day), startOf(day.plusDays(1)));

        assertThat(report.get("days")).hasSize(1);
        assertThat(report.get("methods")).hasSize(2);
        assertThat(report.get("cards").get("declineReasons")).isEmpty();
    }

    @Test
    void ninetyTwoLocalDaysAreAllowedAcrossADaylightSavingChange() {
        var api = new PaymentsApi(http);
        ZoneId newYork = ZoneId.of("America/New_York");
        // 1 Sep to 2 Dec in New York is 92 calendar days, and 92 days and one hour (clocks go back on 1 Nov).
        Instant from = LocalDate.of(2026, 9, 1).atStartOfDay(newYork).toInstant();
        Instant to = LocalDate.of(2026, 12, 2).atStartOfDay(newYork).toInstant();

        var response = api.get("/payments/report?from=" + from + "&to=" + to + "&timeZone=America/New_York");

        assertThat(response.getStatusCode()).as(String.valueOf(response.getBody())).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody().get("days")).hasSize(92);
    }

    @Test
    void theWindowMustBeValid() {
        var api = new PaymentsApi(http);
        Instant now = clock.instant();

        for (String query : List.of(
                "",
                "?from=" + now + "&to=" + now,
                "?from=" + now.minus(Duration.ofDays(93)) + "&to=" + now,
                "?from=" + now.minus(Duration.ofHours(1)) + "&timeZone=Mars/Base",
                // Java knows CET as a zone with summer time; Postgres reads it as the fixed +01:00 abbreviation.
                "?from=" + now.minus(Duration.ofHours(1)) + "&timeZone=CET",
                "?from=" + now.minus(Duration.ofHours(1)) + "&currency=brl")) {
            var response = api.get("/payments/report" + query);
            assertThat(response.getStatusCode()).as(query).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
            assertThat(problemType(response)).as(query).isEqualTo(problem("validation"));
        }
    }
}
