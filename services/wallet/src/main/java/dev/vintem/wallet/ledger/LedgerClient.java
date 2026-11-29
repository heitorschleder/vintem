package dev.vintem.wallet.ledger;

import com.fasterxml.jackson.databind.JsonNode;
import dev.vintem.wallet.error.WalletException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.boot.http.client.ClientHttpRequestFactoryBuilder;
import org.springframework.boot.http.client.ClientHttpRequestFactorySettings;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * HTTP client for the ledger service. The wallet keeps no balances of its own. Every posting carries
 * an idempotency key, so retries are safe.
 */
@Component
public class LedgerClient {

    public record LedgerAccount(UUID id, long balanceMinor, String currency) {}

    public record LedgerPosting(UUID accountId, String direction, long amountMinor, String currency) {}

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

    /**
     * Posts a journal entry and returns its id; a replay of the same key returns the first entry. An
     * insufficient balance is {@code insufficient-balance}; any other 4xx is a
     * {@link LedgerRejectedException} that no retry will fix.
     */
    public UUID post(String idempotencyKey, String description, List<LedgerPosting> postings) {
        try {
            JsonNode entry = http.post().uri("/journal-entries")
                    .header("Idempotency-Key", idempotencyKey)
                    .body(Map.of("description", description, "postings", postings))
                    .retrieve()
                    .body(JsonNode.class);
            return UUID.fromString(entry.get("id").asText());
        } catch (HttpClientErrorException e) {
            if (e.getStatusCode() == HttpStatus.UNPROCESSABLE_ENTITY
                    && e.getResponseBodyAsString().contains("/problems/insufficient-balance")) {
                throw WalletException.insufficientBalance();
            }
            throw new LedgerRejectedException("ledger rejected entry " + idempotencyKey + ": " + e.getResponseBodyAsString(), e);
        } catch (RestClientException e) {
            // Connection errors, timeouts and 5xx: the entry may or may not exist; retrying with the key is safe.
            throw new LedgerUnavailableException("could not post entry " + idempotencyKey + " to the ledger", e);
        }
    }
}
