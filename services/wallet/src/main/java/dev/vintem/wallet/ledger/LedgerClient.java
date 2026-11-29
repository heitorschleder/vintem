package dev.vintem.wallet.ledger;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Duration;
import java.util.UUID;
import org.springframework.boot.http.client.ClientHttpRequestFactoryBuilder;
import org.springframework.boot.http.client.ClientHttpRequestFactorySettings;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/** HTTP client for the ledger service. The wallet keeps no balances of its own. */
@Component
public class LedgerClient {

    public record LedgerAccount(UUID id, long balanceMinor, String currency) {}

    private final RestClient http;

    public LedgerClient(RestClient.Builder builder, LedgerProperties properties) {
        var settings = ClientHttpRequestFactorySettings.defaults()
                .withConnectTimeout(Duration.ofSeconds(2))
                .withReadTimeout(Duration.ofSeconds(5));
        this.http = builder.baseUrl(properties.baseUrl())
                .requestFactory(ClientHttpRequestFactoryBuilder.detect().build(settings))
                .build();
    }

    public LedgerAccount account(UUID id) {
        try {
            JsonNode body = http.get().uri("/accounts/{id}", id).retrieve().body(JsonNode.class);
            return new LedgerAccount(id, body.get("balanceMinor").asLong(), body.get("currency").asText());
        } catch (HttpClientErrorException e) {
            throw new LedgerRejectedException("ledger account " + id + " could not be read: " + e.getResponseBodyAsString(), e);
        } catch (RestClientException e) {
            throw new LedgerUnavailableException("could not read ledger account " + id, e);
        }
    }
}
