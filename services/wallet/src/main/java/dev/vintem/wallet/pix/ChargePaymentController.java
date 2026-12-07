package dev.vintem.wallet.pix;

import dev.vintem.wallet.error.WalletException;
import dev.vintem.wallet.holder.Holder;
import dev.vintem.wallet.session.CurrentHolder;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.time.Instant;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Merchant Pix charges paid by the signed-in holder (ADR 0019). A POST takes the charge's
 * copy-and-paste code and needs an {@code Idempotency-Key}; repeating it returns the same payment with
 * {@code Idempotent-Replayed: true}, and finishes it if payments was down. The amount is the charge's.
 */
@RestController
@RequestMapping("/pix/charge-payments")
public class ChargePaymentController {

    private static final int MAX_KEY_LENGTH = 255;

    public record PayRequest(@NotBlank @Size(max = 512) String copyPaste) {}

    public record ChargePaymentResponse(UUID id, String status, String txid, UUID paymentId, String merchantName,
            long amountMinor, String currency, Instant createdAt, Instant completedAt) {

        static ChargePaymentResponse of(ChargePayment payment) {
            return new ChargePaymentResponse(payment.id(), payment.status().name(), payment.txid(), payment.paymentId(),
                    payment.merchantName(), payment.amountMinor(), TransferService.CURRENCY, payment.createdAt(),
                    payment.completedAt());
        }
    }

    private final ChargePaymentService service;

    public ChargePaymentController(ChargePaymentService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<ChargePaymentResponse> pay(@RequestAttribute(CurrentHolder.ATTRIBUTE) Holder holder,
            @RequestHeader("Idempotency-Key") String key, @Valid @RequestBody PayRequest request) {
        if (key.isBlank() || key.length() > MAX_KEY_LENGTH) {
            throw WalletException.invalidIdempotencyKey(MAX_KEY_LENGTH);
        }
        var result = service.create(holder, key, request.copyPaste());
        var body = ChargePaymentResponse.of(result.payment());
        if (result.replayed()) {
            return ResponseEntity.ok().header("Idempotent-Replayed", "true").body(body);
        }
        return ResponseEntity.status(HttpStatus.CREATED).location(URI.create("/pix/charge-payments/" + body.id())).body(body);
    }

    @GetMapping("/{id}")
    public ChargePaymentResponse get(@RequestAttribute(CurrentHolder.ATTRIBUTE) Holder holder, @PathVariable UUID id) {
        return ChargePaymentResponse.of(service.get(holder, id));
    }
}
