package dev.vintem.wallet.ledger;

import com.fasterxml.jackson.databind.JsonNode;
import dev.vintem.wallet.error.WalletException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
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

    /** One posting on an account, as the ledger's statement returns it. */
    public record LedgerLine(long seq, UUID entryId, String description, String direction, long amountMinor,
            long balanceAfterMinor, Instant createdAt) {}

    public record LedgerStatement(List<LedgerLine> items, Long nextBefore) {}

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

    /** Postings on an account, newest first; {@code before} is the ledger's keyset cursor (posting sequence). */
    public LedgerStatement statement(UUID accountId, Long before, int limit) {
        try {
            JsonNode body = http.get()
                    .uri(uri -> uri.path("/accounts/{id}/postings").queryParam("limit", limit)
                            .queryParamIfPresent("before", Optional.ofNullable(before)).build(accountId))
                    .retrieve()
                    .body(JsonNode.class);
            List<LedgerLine> items = new ArrayList<>();
            for (JsonNode line : body.get("items")) {
                items.add(new LedgerLine(line.get("seq").asLong(), UUID.fromString(line.get("entryId").asText()),
                        line.get("description").asText(), line.get("direction").asText(), line.get("amountMinor").asLong(),
                        line.get("balanceAfterMinor").asLong(), Instant.parse(line.get("createdAt").asText())));
            }
            JsonNode next = body.get("nextBefore");
            return new LedgerStatement(items, next == null || next.isNull() ? null : next.asLong());
        } catch (HttpClientErrorException e) {
            throw new LedgerRejectedException("statement of ledger account " + accountId + " could not be read: " + e.getResponseBodyAsString(), e);
        } catch (RestClientException e) {
            throw new LedgerUnavailableException("could not read the statement of ledger account " + accountId, e);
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
