package dev.vintem.payments.payment;

import dev.vintem.payments.error.PaymentException;
import dev.vintem.payments.idempotency.IdempotentResponse;
import dev.vintem.payments.merchant.CurrentMerchant;
import dev.vintem.payments.merchant.Merchant;
import jakarta.validation.Valid;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Every request acts for the merchant of its API key. Every POST needs an {@code Idempotency-Key}. A repeated key returns the first response again
 * with {@code Idempotent-Replayed: true}.
 */
@RestController
@RequestMapping("/payments")
public class PaymentController {

    private static final int MAX_KEY_LENGTH = 255;

    private final PaymentService service;

    public PaymentController(PaymentService service) {
        this.service = service;
    }

    @PostMapping("/card")
    public ResponseEntity<String> createCard(@RequestAttribute(CurrentMerchant.ATTRIBUTE) Merchant merchant,
            @RequestHeader("Idempotency-Key") String key, @Valid @RequestBody CreateCardPaymentRequest request) {
        return respond(service.createCard(merchant, checked(key), request));
    }

    @PostMapping("/pix")
    public ResponseEntity<String> createPix(@RequestAttribute(CurrentMerchant.ATTRIBUTE) Merchant merchant,
            @RequestHeader("Idempotency-Key") String key, @Valid @RequestBody CreatePixChargeRequest request) {
        return respond(service.createPix(merchant, checked(key), request));
    }

    @GetMapping
    public PaymentPage list(@RequestAttribute(CurrentMerchant.ATTRIBUTE) Merchant merchant,
            @RequestParam(defaultValue = "20") int limit, @RequestParam(required = false) UUID startingAfter) {
        return service.list(merchant, limit, startingAfter);
    }

    @GetMapping("/summary")
    public PaymentSummary summary(@RequestAttribute(CurrentMerchant.ATTRIBUTE) Merchant merchant,
            @RequestParam(required = false) Instant from, @RequestParam(required = false) Instant to,
            @RequestParam(defaultValue = "BRL") String currency) {
        return service.summary(merchant, from, to, currency);
    }

    @GetMapping("/{id}/operations")
    public Map<String, List<OperationView>> operations(@RequestAttribute(CurrentMerchant.ATTRIBUTE) Merchant merchant,
            @PathVariable UUID id) {
        return Map.of("data", service.operations(merchant, id));
    }

    @GetMapping("/{id}")
    public PaymentResponse get(@RequestAttribute(CurrentMerchant.ATTRIBUTE) Merchant merchant, @PathVariable UUID id) {
        return service.get(merchant, id);
    }

    @PostMapping("/{id}/capture")
    public ResponseEntity<String> capture(@RequestAttribute(CurrentMerchant.ATTRIBUTE) Merchant merchant,
            @PathVariable UUID id, @RequestHeader("Idempotency-Key") String key,
            @Valid @RequestBody(required = false) CaptureRequest request) {
        return respond(service.capture(merchant, id, checked(key), request == null ? new CaptureRequest(null) : request));
    }

    @PostMapping("/{id}/void")
    public ResponseEntity<String> voidAuthorization(@RequestAttribute(CurrentMerchant.ATTRIBUTE) Merchant merchant,
            @PathVariable UUID id, @RequestHeader("Idempotency-Key") String key) {
        return respond(service.voidAuthorization(merchant, id, checked(key)));
    }

    @PostMapping("/{id}/refunds")
    public ResponseEntity<String> refund(@RequestAttribute(CurrentMerchant.ATTRIBUTE) Merchant merchant,
            @PathVariable UUID id, @RequestHeader("Idempotency-Key") String key, @Valid @RequestBody RefundRequest request) {
        return respond(service.refund(merchant, id, checked(key), request));
    }

    private static String checked(String key) {
        if (key.isBlank() || key.length() > MAX_KEY_LENGTH) {
            throw PaymentException.invalidIdempotencyKey(MAX_KEY_LENGTH);
        }
        return key;
    }

    private static ResponseEntity<String> respond(IdempotentResponse response) {
        var builder = ResponseEntity.status(response.status()).contentType(MediaType.APPLICATION_JSON);
        if (response.replayed()) {
            builder.header("Idempotent-Replayed", "true");
        }
        return builder.body(response.body());
    }
}
