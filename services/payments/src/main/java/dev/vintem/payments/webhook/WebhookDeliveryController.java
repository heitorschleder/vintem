package dev.vintem.payments.webhook;

import dev.vintem.payments.error.PaymentException;
import dev.vintem.payments.merchant.CurrentMerchant;
import dev.vintem.payments.merchant.Merchant;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** The merchant's webhook log: what was sent, what the endpoint answered, and a manual retry. */
@RestController
@RequestMapping("/webhook-deliveries")
@Tag(name = "Webhooks", description = "Endpoints that receive signed payment events.")
public class WebhookDeliveryController {

    private static final int MAX_PAGE = 100;

    public record DeliveryList(List<DeliveryView> data) {}

    private final WebhookDeliveryRepository deliveries;
    private final TransactionTemplate tx;
    private final Clock clock;

    public WebhookDeliveryController(WebhookDeliveryRepository deliveries, TransactionTemplate tx, Clock clock) {
        this.deliveries = deliveries;
        this.tx = tx;
        this.clock = clock;
    }

    @GetMapping
    public DeliveryList list(@RequestAttribute(CurrentMerchant.ATTRIBUTE) Merchant merchant,
            @RequestParam(required = false) UUID endpointId, @RequestParam(required = false) DeliveryStatus status,
            @RequestParam(defaultValue = "20") int limit) {
        if (limit < 1 || limit > MAX_PAGE) {
            throw PaymentException.validation("limit must be between 1 and " + MAX_PAGE);
        }
        return new DeliveryList(deliveries.list(merchant.id(), endpointId, status, limit));
    }

    @GetMapping("/{id}")
    public DeliveryView get(@RequestAttribute(CurrentMerchant.ATTRIBUTE) Merchant merchant, @PathVariable UUID id) {
        return deliveries.find(merchant.id(), id).orElseThrow(() -> PaymentException.deliveryNotFound(id));
    }

    @PostMapping("/{id}/retry")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public DeliveryView retry(@RequestAttribute(CurrentMerchant.ATTRIBUTE) Merchant merchant, @PathVariable UUID id) {
        return tx.execute(status -> {
            DeliveryView delivery = deliveries.find(merchant.id(), id).orElseThrow(() -> PaymentException.deliveryNotFound(id));
            if (!deliveries.retry(merchant.id(), id, clock.instant())) {
                throw PaymentException.deliveryNotRetryable(id, delivery.status());
            }
            return deliveries.find(merchant.id(), id).orElseThrow();
        });
    }
}
