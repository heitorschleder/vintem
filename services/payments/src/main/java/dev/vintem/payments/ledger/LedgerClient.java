package dev.vintem.payments.ledger;

import com.fasterxml.jackson.databind.JsonNode;
import dev.vintem.payments.error.PaymentException;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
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

/** HTTP client for the ledger service. Every posting carries an idempotency key, so retries are safe. */
@Component
public class LedgerClient {

    public record LedgerAccount(UUID id, String type, String currency) {}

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

    public Optional<LedgerAccount> account(UUID id) {
        try {
            JsonNode body = http.get().uri("/accounts/{id}", id).retrieve().body(JsonNode.class);
            return Optional.of(new LedgerAccount(id, body.get("type").asText(), body.get("currency").asText()));
        } catch (HttpClientErrorException.NotFound e) {
            return Optional.empty();
        } catch (RestClientException e) {
            throw new LedgerUnavailableException("could not read ledger account " + id, e);
        }
    }

    /**
     * Posts a journal entry. A replay of the same key is a success. The only business error expected
     * from the ledger is an insufficient balance; any other 4xx is a {@link LedgerRejectedException}
     * (wrong account or currency in configuration or data) that no retry will fix. Returns the entry's id,
     * the same one on a replay.
     */
    public UUID post(String idempotencyKey, String description, List<LedgerPosting> postings) {
        return post(idempotencyKey, description, postings, null);
    }

    /**
     * As {@link #post(String, String, List)}, dated {@code occurredAt} when not null: a backdated entry, which the
     * ledger accepts only in the sandbox (the sample history, ADR 0024).
     */
    public UUID post(String idempotencyKey, String description, List<LedgerPosting> postings, Instant occurredAt) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("description", description);
        body.put("postings", postings);
        if (occurredAt != null) {
            body.put("occurredAt", occurredAt.toString());
        }
        try {
            JsonNode entry = http.post().uri("/journal-entries")
                    .header("Idempotency-Key", idempotencyKey)
                    .body(body)
                    .retrieve()
                    .body(JsonNode.class);
            return UUID.fromString(entry.get("id").asText());
        } catch (HttpClientErrorException e) {
            if (e.getStatusCode() == HttpStatus.UNPROCESSABLE_ENTITY
                    && e.getResponseBodyAsString().contains("/problems/insufficient-balance")) {
                throw PaymentException.insufficientBalance();
            }
            throw new LedgerRejectedException("ledger rejected entry " + idempotencyKey + ": " + e.getResponseBodyAsString(), e);
        } catch (RestClientException e) {
            // Connection errors, timeouts and 5xx: the entry may or may not exist; retrying with the key is safe.
            throw new LedgerUnavailableException("could not post entry " + idempotencyKey + " to the ledger", e);
        }
    }
}
