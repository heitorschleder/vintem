package dev.vintem.payments.webhook;

import dev.vintem.payments.error.PaymentException;
import dev.vintem.payments.merchant.CurrentMerchant;
import dev.vintem.payments.merchant.Merchant;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.net.URI;
import java.net.URISyntaxException;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Where a merchant receives payment events. Every endpoint gets every event type. */
@RestController
@RequestMapping("/webhook-endpoints")
@Tag(name = "Webhooks", description = "Endpoints that receive signed payment events.")
public class WebhookEndpointController {

    static final int MAX_ENDPOINTS = 5;
    private static final int MAX_URL_LENGTH = 2048;

    public record CreateEndpointRequest(@NotNull String url) {}

    public record EndpointView(UUID id, String url, Instant createdAt) {
        static EndpointView of(WebhookEndpoint endpoint) {
            return new EndpointView(endpoint.id(), endpoint.url(), endpoint.createdAt());
        }
    }

    /** The creation response: the only one that carries the signing secret. */
    public record CreatedEndpoint(UUID id, String url, String secret, Instant createdAt) {}

    public record EndpointList(List<EndpointView> data) {}

    private final WebhookEndpointRepository endpoints;
    private final TransactionTemplate tx;
    private final Clock clock;

    public WebhookEndpointController(WebhookEndpointRepository endpoints, TransactionTemplate tx, Clock clock) {
        this.endpoints = endpoints;
        this.tx = tx;
        this.clock = clock;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public CreatedEndpoint create(@RequestAttribute(CurrentMerchant.ATTRIBUTE) Merchant merchant,
            @Valid @RequestBody CreateEndpointRequest request) {
        String url = checkedUrl(request.url());
        return tx.execute(status -> {
            endpoints.lockMerchant(merchant.id());
            if (endpoints.enabledOf(merchant.id()).size() >= MAX_ENDPOINTS) {
                throw PaymentException.endpointLimit(MAX_ENDPOINTS);
            }
            var endpoint = new WebhookEndpoint(UUID.randomUUID(), merchant.id(), url, WebhookSignature.newSecret(), true,
                    clock.instant());
            endpoints.insert(endpoint);
            return new CreatedEndpoint(endpoint.id(), endpoint.url(), endpoint.secret(), endpoint.createdAt());
        });
    }

    @GetMapping
    public EndpointList list(@RequestAttribute(CurrentMerchant.ATTRIBUTE) Merchant merchant) {
        return new EndpointList(endpoints.enabledOf(merchant.id()).stream().map(EndpointView::of).toList());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@RequestAttribute(CurrentMerchant.ATTRIBUTE) Merchant merchant, @PathVariable UUID id) {
        boolean disabled = Boolean.TRUE.equals(tx.execute(status -> endpoints.disable(merchant.id(), id, clock.instant())));
        if (!disabled) {
            throw PaymentException.endpointNotFound(id);
        }
    }

    /**
     * Absolute http(s) URL without credentials. Private and loopback hosts are allowed because the
     * sandbox delivers to receivers on the developer's machine; production must block them (ADR 0007).
     */
    private static String checkedUrl(String url) {
        if (url.length() > MAX_URL_LENGTH) {
            throw PaymentException.validation("url must be at most " + MAX_URL_LENGTH + " characters");
        }
        try {
            URI uri = new URI(url);
            boolean http = "http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme());
            if (!http || uri.getHost() == null || uri.getRawUserInfo() != null) {
                throw PaymentException.validation("url must be an absolute http or https URL without user info");
            }
            return url;
        } catch (URISyntaxException e) {
            throw PaymentException.validation("url is not a valid URL");
        }
    }
}
