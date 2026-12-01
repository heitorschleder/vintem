package dev.vintem.payments.merchant;

import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** The merchant manages its own keys. The key itself appears only in the creation response. */
@RestController
@RequestMapping("/api-keys")
@Tag(name = "API keys", description = "Issue, list and revoke the merchant's API keys.")
public class ApiKeyController {

    public record CreateKeyRequest(@NotBlank @Size(max = 100) String label) {}

    public record KeyView(UUID id, String label, String hint, Instant createdAt, Instant lastUsedAt, Instant revokedAt) {
        static KeyView of(ApiKey key) {
            return new KeyView(key.id(), key.label(), key.hint(), key.createdAt(), key.lastUsedAt(), key.revokedAt());
        }
    }

    public record KeyList(List<KeyView> data) {}

    private final MerchantService merchants;

    public ApiKeyController(MerchantService merchants) {
        this.merchants = merchants;
    }

    @GetMapping
    public KeyList list(@RequestAttribute(CurrentMerchant.ATTRIBUTE) Merchant merchant) {
        return new KeyList(merchants.keys(merchant).stream().map(KeyView::of).toList());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public MerchantService.IssuedKey create(@RequestAttribute(CurrentMerchant.ATTRIBUTE) Merchant merchant,
            @Valid @RequestBody CreateKeyRequest request) {
        return merchants.createKey(merchant, request.label());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revoke(@RequestAttribute(CurrentMerchant.ATTRIBUTE) Merchant merchant, @PathVariable UUID id) {
        merchants.revokeKey(merchant, id);
    }
}
