package dev.vintem.wallet.payments;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.vintem.wallet.error.WalletException;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.springframework.boot.http.client.ClientHttpRequestFactoryBuilder;
import org.springframework.boot.http.client.ClientHttpRequestFactorySettings;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * HTTP client for payments' wallet rail (ADR 0019): read a merchant's Pix charge and pay it from a
 * holder's wallet. Payments' business refusals become {@link WalletException}s the app understands.
 */
@Component
public class PaymentsClient {

    public record Charge(UUID paymentId, String txid, String merchantName, long amountMinor, String status, Instant expiresAt) {}

    public record Paid(UUID paymentId, String merchantName, long amountMinor, UUID ledgerEntryId) {}

    private static final String TOKEN_HEADER = "X-Wallet-Rail-Token";

    private final RestClient http;
    private final ObjectMapper json;

    public PaymentsClient(RestClient.Builder builder, PaymentsProperties properties, ObjectMapper json) {
        var settings = ClientHttpRequestFactorySettings.defaults()
                .withConnectTimeout(Duration.ofSeconds(2))
                // Payments posts to the ledger inside the call (up to 7 s of its own timeouts).
                .withReadTimeout(Duration.ofSeconds(10));
        this.http = builder.baseUrl(properties.baseUrl())
                .defaultHeader(TOKEN_HEADER, properties.token() == null ? "" : properties.token())
                .requestFactory(ClientHttpRequestFactoryBuilder.detect().build(settings))
                .build();
        this.json = json;
    }

    public Charge charge(String txid) {
        try {
            JsonNode body = http.get().uri("/wallet-rail/pix/charges/{txid}", txid).retrieve().body(JsonNode.class);
            return new Charge(UUID.fromString(body.get("paymentId").asText()), txid, body.get("merchantName").asText(),
                    body.get("amountMinor").asLong(), body.get("status").asText(), Instant.parse(body.get("expiresAt").asText()));
        } catch (HttpClientErrorException e) {
            throw refusal(e, "reading Pix charge " + txid);
        } catch (RestClientException e) {
            throw new PaymentsUnavailableException("could not read Pix charge " + txid + " from payments", e);
        }
    }

    /** Pays the charge from {@code payerAccountId}; a retry with the same reference is safe. */
    public Paid pay(String txid, UUID payerAccountId, String payerReference) {
        try {
            JsonNode body = http.post().uri("/wallet-rail/pix/charges/{txid}/payments", txid)
                    .body(Map.of("payerAccountId", payerAccountId, "payerReference", payerReference))
                    .retrieve()
                    .body(JsonNode.class);
            return new Paid(UUID.fromString(body.get("paymentId").asText()), body.get("merchantName").asText(),
                    body.get("amountMinor").asLong(), UUID.fromString(body.get("ledgerEntryId").asText()));
        } catch (HttpClientErrorException e) {
            throw refusal(e, "paying Pix charge " + txid);
        } catch (RestClientException e) {
            // Timeouts and 5xx: the payment may or may not have happened; a retry with the reference is safe.
            throw new PaymentsUnavailableException("could not pay Pix charge " + txid + " through payments", e);
        }
    }

    private RuntimeException refusal(HttpClientErrorException e, String what) {
        String slug = slug(e);
        return switch (slug) {
            case "payment-not-found" -> WalletException.chargeNotFound();
            case "pix-charge-expired" -> WalletException.chargeExpired();
            case "charge-already-paid" -> WalletException.chargeAlreadyPaid();
            case "charge-payment-in-progress" -> WalletException.chargePaymentInProgress();
            case "insufficient-balance" -> WalletException.insufficientBalanceForCharge();
            case "invalid-state" -> WalletException.chargeNotPayable();
            default -> new PaymentsRejectedException("payments refused " + what + ": " + e.getStatusCode() + " "
                    + e.getResponseBodyAsString(), e);
        };
    }

    private String slug(HttpClientErrorException e) {
        try {
            String type = json.readTree(e.getResponseBodyAsByteArray()).path("type").asText("");
            return type.substring(type.lastIndexOf('/') + 1);
        } catch (IOException notJson) {
            return "";
        }
    }
}
