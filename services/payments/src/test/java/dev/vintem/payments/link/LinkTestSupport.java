package dev.vintem.payments.link;

import com.fasterxml.jackson.databind.JsonNode;
import dev.vintem.payments.PaymentsApi;
import dev.vintem.pix.BrCode;
import java.time.Instant;
import java.time.YearMonth;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

/** Calls the public payment-link API the way the pay page does: no credential. */
final class LinkTestSupport {

    private final TestRestTemplate http;

    LinkTestSupport(TestRestTemplate http) {
        this.http = http;
    }

    static String createLink(PaymentsApi merchant, long amountMinor, Instant expiresAt) {
        Map<String, Object> body = new HashMap<>();
        body.put("amountMinor", amountMinor);
        body.put("currency", "BRL");
        body.put("description", "Cesta de Natal");
        if (expiresAt != null) {
            body.put("expiresAt", expiresAt.toString());
        }
        return PaymentsApi.id(merchant.post("/payment-links", null, body)).toString();
    }

    ResponseEntity<JsonNode> view(String linkId) {
        return http.getForEntity("/public/payment-links/" + linkId, JsonNode.class);
    }

    ResponseEntity<JsonNode> pix(String linkId) {
        return http.postForEntity("/public/payment-links/" + linkId + "/pix", null, JsonNode.class);
    }

    ResponseEntity<JsonNode> card(String linkId, String key, String number) {
        YearMonth expiry = YearMonth.now().plusYears(2);
        var headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("Idempotency-Key", key);
        var body = Map.of("card", Map.of("number", number, "expMonth", expiry.getMonthValue(), "expYear", expiry.getYear(),
                "cvc", "123", "holderName", "Ana Lima"));
        return http.postForEntity("/public/payment-links/" + linkId + "/card", new HttpEntity<>(body, headers), JsonNode.class);
    }

    /** The txid of the link's Pix charge, read from its BR Code as a wallet would. */
    String pixTxid(String linkId) {
        var response = pix(linkId);
        PaymentsApi.expect2xx(response);
        return BrCode.parse(response.getBody().get("pix").get("copyPaste").asText()).txid();
    }

    ResponseEntity<JsonNode> sandboxBankPays(String txid) {
        return http.postForEntity("/sandbox/pix/" + txid + "/pay", null, JsonNode.class);
    }

    static String status(ResponseEntity<JsonNode> response) {
        return response.getBody().get("status").asText();
    }

    static String key() {
        return "link-" + UUID.randomUUID();
    }
}
