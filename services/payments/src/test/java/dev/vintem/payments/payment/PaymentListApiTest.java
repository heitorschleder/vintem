package dev.vintem.payments.payment;

import static dev.vintem.payments.PaymentsApi.problem;
import static dev.vintem.payments.PaymentsApi.problemType;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import dev.vintem.payments.PaymentsApi;
import dev.vintem.payments.PaymentsTestBase;
import dev.vintem.payments.TestMerchants;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;

class PaymentListApiTest extends PaymentsTestBase {

    @Autowired
    TestRestTemplate http;

    @Test
    void listsTheMerchantsPaymentsNewestFirstWithCursorPagination() {
        var api = new PaymentsApi(http, TestMerchants.create(http).apiKey());
        var other = new PaymentsApi(http, TestMerchants.create(http).apiKey());
        UUID first = api.authorize(100);
        UUID second = api.authorize(200);
        UUID third = api.authorize(300);
        other.authorize(400);

        JsonNode page1 = api.get("/payments?limit=2").getBody();
        assertThat(ids(page1)).containsExactly(third, second);
        assertThat(page1.get("hasMore").asBoolean()).isTrue();

        JsonNode page2 = api.get("/payments?limit=2&startingAfter=" + second).getBody();
        assertThat(ids(page2)).containsExactly(first);
        assertThat(page2.get("hasMore").asBoolean()).isFalse();
    }

    @Test
    void limitMustBeBetween1And100() {
        var api = new PaymentsApi(http);

        for (String limit : List.of("0", "101")) {
            var response = api.get("/payments?limit=" + limit);
            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
            assertThat(problemType(response)).isEqualTo(problem("validation"));
        }
    }

    @Test
    void aCursorFromAnotherMerchantIsRejected() {
        var api = new PaymentsApi(http, TestMerchants.create(http).apiKey());
        UUID foreign = new PaymentsApi(http).authorize(100);

        assertThat(problemType(api.get("/payments?startingAfter=" + foreign))).isEqualTo(problem("payment-not-found"));
    }

    private static List<UUID> ids(JsonNode page) {
        List<UUID> ids = new ArrayList<>();
        page.get("data").forEach(p -> ids.add(UUID.fromString(p.get("id").asText())));
        return ids;
    }
}
