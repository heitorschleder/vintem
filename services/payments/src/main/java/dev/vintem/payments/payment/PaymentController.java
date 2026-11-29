package dev.vintem.payments.payment;

import dev.vintem.payments.error.PaymentException;
import dev.vintem.payments.idempotency.IdempotentResponse;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Every POST needs an {@code Idempotency-Key}. A repeated key returns the first response again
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
    public ResponseEntity<String> createCard(
            @RequestHeader("Idempotency-Key") String key, @Valid @RequestBody CreateCardPaymentRequest request) {
        return respond(service.createCard(checked(key), request));
    }

    @PostMapping("/pix")
    public ResponseEntity<String> createPix(
            @RequestHeader("Idempotency-Key") String key, @Valid @RequestBody CreatePixChargeRequest request) {
        return respond(service.createPix(checked(key), request));
    }

    @GetMapping("/{id}")
    public PaymentResponse get(@PathVariable UUID id) {
        return service.get(id);
    }

    @PostMapping("/{id}/capture")
    public ResponseEntity<String> capture(@PathVariable UUID id, @RequestHeader("Idempotency-Key") String key,
            @Valid @RequestBody(required = false) CaptureRequest request) {
        return respond(service.capture(id, checked(key), request == null ? new CaptureRequest(null) : request));
    }

    @PostMapping("/{id}/void")
    public ResponseEntity<String> voidAuthorization(@PathVariable UUID id, @RequestHeader("Idempotency-Key") String key) {
        return respond(service.voidAuthorization(id, checked(key)));
    }

    @PostMapping("/{id}/refunds")
    public ResponseEntity<String> refund(@PathVariable UUID id, @RequestHeader("Idempotency-Key") String key,
            @Valid @RequestBody RefundRequest request) {
        return respond(service.refund(id, checked(key), request));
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
