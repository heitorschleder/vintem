package dev.vintem.payments.merchant;

import dev.vintem.payments.error.PaymentException;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Instant;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RestController;

/** Who the caller is: the merchant of the API key, and which of its keys was used. */
@RestController
@Tag(name = "Merchant", description = "The merchant of the API key.")
public class MerchantController {

    public record MerchantView(UUID id, String name, UUID ledgerAccountId, Instant createdAt, UUID apiKeyId) {}

    private final ApiKeyRepository keys;

    public MerchantController(ApiKeyRepository keys) {
        this.keys = keys;
    }

    @GetMapping("/merchant")
    public MerchantView current(@RequestAttribute(CurrentMerchant.ATTRIBUTE) Merchant merchant,
            @RequestAttribute(CurrentMerchant.KEY_HASH) String keyHash) {
        UUID keyId = keys.idByHash(keyHash).orElseThrow(PaymentException::apiKeyRejected);
        return new MerchantView(merchant.id(), merchant.name(), merchant.ledgerAccountId(), merchant.createdAt(), keyId);
    }
}
