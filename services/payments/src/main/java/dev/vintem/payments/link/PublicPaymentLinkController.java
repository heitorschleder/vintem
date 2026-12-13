package dev.vintem.payments.link;

import dev.vintem.payments.card.CardDetails;
import dev.vintem.payments.error.PaymentException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The buyer's API behind the public pay page. No credential: the link id (a random UUID) is what the buyer holds,
 * and the answers carry nothing about the merchant beyond its name.
 */
@RestController
@RequestMapping("/public/payment-links/{id}")
@Tag(name = "Payment links (public)", description = "What the public pay page calls; needs no API key.")
public class PublicPaymentLinkController {

    private static final int MAX_KEY_LENGTH = 255;

    public record PayByCardRequest(@NotNull @Valid CardDetails card) {}

    private final PaymentLinkPayments payments;

    public PublicPaymentLinkController(PaymentLinkPayments payments) {
        this.payments = payments;
    }

    @Operation(summary = "Read a payment link as its buyer sees it")
    @GetMapping
    public PublicPaymentLinkView get(@PathVariable UUID id) {
        return payments.view(id);
    }

    @Operation(summary = "Get the link's Pix code, creating the charge on first call")
    @PostMapping("/pix")
    public PublicPaymentLinkView pix(@PathVariable UUID id) {
        return payments.pix(id);
    }

    @Operation(summary = "Pay the link by card: authorize and capture the full amount",
            description = "200 when the card was captured or declined; 202 when the capture is still being posted.")
    @PostMapping("/card")
    public ResponseEntity<PaymentLinkPayments.CardResult> card(@PathVariable UUID id,
            @RequestHeader("Idempotency-Key") String key, @Valid @RequestBody PayByCardRequest request) {
        if (key.isBlank() || key.length() > MAX_KEY_LENGTH) {
            throw PaymentException.invalidIdempotencyKey(MAX_KEY_LENGTH);
        }
        var result = payments.card(id, key, request.card());
        return ResponseEntity.status(result.payment().status().equals("AUTHORIZED") ? 202 : 200).body(result);
    }
}
