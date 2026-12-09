package dev.vintem.payments.payment;

import static dev.vintem.payments.PaymentsApi.key;
import static dev.vintem.payments.PaymentsApi.pixRequest;
import static org.assertj.core.api.Assertions.assertThat;

import dev.vintem.payments.PaymentsApi;
import dev.vintem.payments.PaymentsTestBase;
import dev.vintem.payments.TestMerchants;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class PaymentExportApiTest extends PaymentsTestBase {

    @Autowired
    TestRestTemplate http;

    private ResponseEntity<String> export(String apiKey, String query) {
        var headers = new HttpHeaders();
        headers.setBearerAuth(apiKey);
        return http.exchange("/payments/export" + query, HttpMethod.GET, new HttpEntity<>(headers), String.class);
    }

    @Test
    void writesTheFilteredPaymentsAsCsvAcrossSeveralPages() {
        String apiKey = TestMerchants.create(http).apiKey();
        var api = new PaymentsApi(http, apiKey);
        String first = api.captured(1234).toString();
        String second = api.captured(500).toString();
        var pix = pixRequest(700);
        pix.put("description", "=HYPERLINK(\"x\"), order 7");
        api.post("/payments/pix", key(), pix);
        String third = api.captured(99).toString();
        new PaymentsApi(http, TestMerchants.create(http).apiKey()).captured(9900);

        ResponseEntity<String> response = export(apiKey, "?method=CARD");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getHeaders().getContentType().toString()).startsWith("text/csv");
        List<String> lines = response.getBody().lines().toList();
        // The byte order mark makes spreadsheet apps read the file as UTF-8 (accents in descriptions).
        assertThat(lines.get(0)).isEqualTo("\uFEFF"
                + "id,created_at,method,status,amount,captured,refunded,currency,description,card_last4,decline_reason,pix_txid");
        assertThat(lines).hasSize(4);
        assertThat(lines.get(1)).startsWith(third + ",").contains(",CARD,CAPTURED,0.99,0.99,0.00,BRL,Order 1001,1111,,");
        assertThat(lines.get(2)).startsWith(second + ",");
        assertThat(lines.get(3)).startsWith(first + ",").contains(",12.34,12.34,");
    }

    @Test
    void ignoresAPageSizeFromTheCaller() {
        String apiKey = TestMerchants.create(http).apiKey();
        var api = new PaymentsApi(http, apiKey);
        api.captured(100);

        assertThat(export(apiKey, "?pageSize=0").getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    void keepsStreamingPastTheServletDefaultAsyncTimeout(@Autowired org.springframework.core.env.Environment env) {
        // Tomcat ends async requests after 30 s by default, which would cut a long download short.
        assertThat(env.getProperty("spring.mvc.async.request-timeout")).isEqualTo("-1");
    }

    @Test
    void escapesMerchantText() {
        String apiKey = TestMerchants.create(http).apiKey();
        var pix = pixRequest(700);
        pix.put("description", "=HYPERLINK(\"x\"), order 7");
        new PaymentsApi(http, apiKey).post("/payments/pix", key(), pix);

        String row = export(apiKey, "").getBody().lines().toList().get(1);

        assertThat(row).contains(",\"'=HYPERLINK(\"\"x\"\"), order 7\",");
    }
}
