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
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;

class PaymentSummaryApiTest extends PaymentsTestBase {

    @Autowired
    TestRestTemplate http;

    @Autowired
    MutableClock clock;

    @Test
    void sumsTheMerchantsMoneyMovementsInTheWindow() {
        var api = new PaymentsApi(http, TestMerchants.create(http).apiKey());
        var other = new PaymentsApi(http, TestMerchants.create(http).apiKey());
        Instant from = clock.instant().minus(Duration.ofHours(1));
        api.captured(1000);
        UUID refunded = api.captured(500);
        PaymentsApi.expect2xx(api.post("/payments/" + refunded + "/refunds", key(), Map.of("amountMinor", 200)));
        api.post("/payments/card", key(), cardRequest(1500, SandboxCards.INSUFFICIENT_FUNDS));
        api.post("/payments/pix", key(), pixRequest(700));
        other.captured(9900);
        Instant to = clock.instant().plus(Duration.ofHours(1));

        JsonNode summary = api.get("/payments/summary?from=" + from + "&to=" + to).getBody();

        assertThat(summary.get("currency").asText()).isEqualTo("BRL");
        assertThat(summary.get("paymentCount").asLong()).isEqualTo(4);
        assertThat(summary.get("cardApproved").asLong()).isEqualTo(2);
        assertThat(summary.get("cardDeclined").asLong()).isEqualTo(1);
        assertThat(summary.get("volumeMinor").asLong()).isEqualTo(1500);
        assertThat(summary.get("refundedMinor").asLong()).isEqualTo(200);
        assertThat(summary.get("refundCount").asLong()).isEqualTo(1);
    }

    @Test
    void anEmptyWindowIsAllZeros() {
        var api = new PaymentsApi(http, TestMerchants.create(http).apiKey());
        api.captured(1000);
        Instant from = clock.instant().plus(Duration.ofHours(1));

        JsonNode summary = api.get("/payments/summary?from=" + from + "&to=" + from.plus(Duration.ofHours(1))).getBody();

        for (String field : List.of("paymentCount", "cardApproved", "cardDeclined", "volumeMinor", "refundedMinor", "refundCount")) {
            assertThat(summary.get(field).asLong()).as(field).isZero();
        }
    }

    @Test
    void theWindowMustBeValid() {
        var api = new PaymentsApi(http);
        Instant now = clock.instant();

        for (String query : List.of(
                "",
                "?from=" + now + "&to=" + now,
                "?from=" + now.minus(Duration.ofDays(32)) + "&to=" + now,
                "?from=" + now.minus(Duration.ofHours(1)) + "&currency=brl")) {
            var response = api.get("/payments/summary" + query);
            assertThat(response.getStatusCode()).as(query).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
            assertThat(problemType(response)).as(query).isEqualTo(problem("validation"));
        }
    }
}
