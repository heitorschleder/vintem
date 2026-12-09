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
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;

class PaymentListFilterApiTest extends PaymentsTestBase {

    @Autowired
    TestRestTemplate http;

    @Autowired
    MutableClock clock;

    private static List<String> ids(JsonNode page) {
        List<String> ids = new ArrayList<>();
        page.get("data").forEach(p -> ids.add(p.get("id").asText()));
        return ids;
    }

    private static String id(JsonNode payment) {
        return payment.get("id").asText();
    }

    @Test
    void filtersByMethodAndStatus() {
        var api = new PaymentsApi(http, TestMerchants.create(http).apiKey());
        String card = api.captured(1000).toString();
        String pix = id(api.post("/payments/pix", key(), pixRequest(700)).getBody());
        String declined = id(api.post("/payments/card", key(), cardRequest(1500, SandboxCards.fresh(SandboxCards.DO_NOT_HONOR))).getBody());

        assertThat(ids(api.get("/payments?method=PIX").getBody())).containsExactly(pix);
        assertThat(ids(api.get("/payments?method=CARD").getBody())).containsExactly(declined, card);
        assertThat(ids(api.get("/payments?status=DECLINED").getBody())).containsExactly(declined);
        assertThat(ids(api.get("/payments?method=CARD&status=CAPTURED").getBody())).containsExactly(card);
    }

    @Test
    void expiredIsTheStatusThePaymentShows() {
        var api = new PaymentsApi(http, TestMerchants.create(http).apiKey());
        var shortLived = pixRequest(1000);
        shortLived.put("expiresInSeconds", 60);
        String expired = id(api.post("/payments/pix", key(), shortLived).getBody());
        clock.advance(Duration.ofSeconds(61));
        String pending = id(api.post("/payments/pix", key(), pixRequest(500)).getBody());

        assertThat(ids(api.get("/payments?status=EXPIRED").getBody())).containsExactly(expired);
        assertThat(ids(api.get("/payments?status=PENDING").getBody())).containsExactly(pending);
    }

    @Test
    void filtersByCreationWindowAndKeepsTheFilterAcrossPages() {
        var api = new PaymentsApi(http, TestMerchants.create(http).apiKey());
        api.captured(100);
        clock.advance(Duration.ofMinutes(5));
        Instant from = clock.instant();
        String first = api.captured(200).toString();
        String second = api.captured(300).toString();
        String third = api.captured(400).toString();
        Instant to = clock.instant().plusMillis(1);
        clock.advance(Duration.ofMinutes(5));
        api.captured(500);

        JsonNode page = api.get("/payments?limit=2&from=" + from + "&to=" + to).getBody();
        assertThat(ids(page)).containsExactly(third, second);
        assertThat(page.get("hasMore").asBoolean()).isTrue();
        JsonNode next = api.get("/payments?limit=2&from=" + from + "&to=" + to + "&startingAfter=" + second).getBody();
        assertThat(ids(next)).containsExactly(first);
        assertThat(next.get("hasMore").asBoolean()).isFalse();
    }

    @Test
    void rejectsUnknownFilterValues() {
        var api = new PaymentsApi(http);
        Instant now = clock.instant();
        for (String query : List.of("?method=BOLETO", "?status=LOST", "?from=" + now + "&to=" + now)) {
            var response = api.get("/payments" + query);
            assertThat(response.getStatusCode()).as(query).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
            assertThat(problemType(response)).as(query).isEqualTo(problem("validation"));
        }
    }
}
