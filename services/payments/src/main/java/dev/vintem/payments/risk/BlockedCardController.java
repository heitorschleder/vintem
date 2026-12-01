package dev.vintem.payments.risk;

import dev.vintem.payments.error.PaymentException;
import dev.vintem.payments.merchant.CurrentMerchant;
import dev.vintem.payments.merchant.Merchant;
import dev.vintem.payments.payment.Payment;
import dev.vintem.payments.payment.PaymentRepository;
import dev.vintem.payments.risk.BlockedCardRepository.BlockedCard;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * A merchant's card blocklist. Cards are blocked by pointing at one of the merchant's own card
 * payments, so the card number never has to be sent again.
 */
@RestController
@RequestMapping("/risk/blocked-cards")
@Tag(name = "Risk", description = "Cards the merchant blocked, by keyed card fingerprint.")
public class BlockedCardController {

    public record BlockCardRequest(@NotNull UUID paymentId, @NotBlank @Size(max = 200) String reason) {}

    public record BlockedCardList(List<BlockedCard> data) {}

    private final BlockedCardRepository blocked;
    private final PaymentRepository payments;
    private final Clock clock;

    public BlockedCardController(BlockedCardRepository blocked, PaymentRepository payments, Clock clock) {
        this.blocked = blocked;
        this.payments = payments;
        this.clock = clock;
    }

    @PostMapping
    @Operation(summary = "Block the card of one of the merchant's card payments")
    @ApiResponse(responseCode = "201", description = "Card blocked",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = BlockedCard.class)))
    @ApiResponse(responseCode = "200", description = "The card was already blocked; the existing block is returned",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = BlockedCard.class)))
    public ResponseEntity<BlockedCard> block(@RequestAttribute(CurrentMerchant.ATTRIBUTE) Merchant merchant,
            @Valid @RequestBody BlockCardRequest request) {
        Payment payment = payments.findById(request.paymentId())
                .filter(p -> p.merchantId().equals(merchant.id()))
                .orElseThrow(() -> PaymentException.paymentNotFound(request.paymentId().toString()));
        if (payment.cardFingerprint() == null) {
            throw PaymentException.validation("payment " + payment.id() + " was not made with a card");
        }
        var result = blocked.block(merchant.id(), payment.cardFingerprint(), payment.cardLast4(), request.reason(),
                clock.instant());
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK).body(result.card());
    }

    @GetMapping
    public BlockedCardList list(@RequestAttribute(CurrentMerchant.ATTRIBUTE) Merchant merchant) {
        return new BlockedCardList(blocked.list(merchant.id()));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unblock(@RequestAttribute(CurrentMerchant.ATTRIBUTE) Merchant merchant, @PathVariable UUID id) {
        if (!blocked.delete(merchant.id(), id)) {
            throw PaymentException.blockedCardNotFound(id);
        }
    }
}
