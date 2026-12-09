package dev.vintem.payments.link;

import dev.vintem.payments.merchant.CurrentMerchant;
import dev.vintem.payments.merchant.Merchant;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * A link is a request for one payment that a buyer pays on a public page, by Pix or card. Creating one moves no
 * money, so it takes no Idempotency-Key (like webhook endpoints).
 */
@RestController
@RequestMapping("/payment-links")
@Tag(name = "Payment links", description = "Links a buyer opens to pay the merchant once, by Pix or card.")
public class PaymentLinkController {

    private final PaymentLinkService service;

    public PaymentLinkController(PaymentLinkService service) {
        this.service = service;
    }

    @Operation(summary = "Create a payment link")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public PaymentLinkView create(@RequestAttribute(CurrentMerchant.ATTRIBUTE) Merchant merchant,
            @Valid @RequestBody CreatePaymentLinkRequest request) {
        return service.create(merchant, request);
    }

    @Operation(summary = "List payment links, newest first (cursor pagination)")
    @GetMapping
    public PaymentLinkPage list(@RequestAttribute(CurrentMerchant.ATTRIBUTE) Merchant merchant,
            @RequestParam(defaultValue = "20") int limit, @RequestParam(required = false) UUID startingAfter) {
        return service.list(merchant, limit, startingAfter);
    }

    @Operation(summary = "Get a payment link")
    @GetMapping("/{id}")
    public PaymentLinkView get(@RequestAttribute(CurrentMerchant.ATTRIBUTE) Merchant merchant, @PathVariable UUID id) {
        return service.get(merchant, id);
    }
}
