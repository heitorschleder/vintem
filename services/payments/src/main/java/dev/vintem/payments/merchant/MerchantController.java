package dev.vintem.payments.merchant;

import dev.vintem.payments.error.PaymentException;
import dev.vintem.payments.user.SessionController.UserView;
import dev.vintem.payments.user.UserRepository;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import dev.vintem.payments.sample.SampleHistoryRepository;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RestController;

/** Who the caller is: the merchant, and either the API key used or the signed-in dashboard user. */
@RestController
@Tag(name = "Merchant", description = "The merchant of the API key or dashboard session.")
public class MerchantController {

    /**
     * @param apiKeyId the key the request was made with; {@code null} for a dashboard session
     * @param user     the signed-in dashboard user; {@code null} for an API key
     */
    public record MerchantView(UUID id, String name, UUID ledgerAccountId, Instant createdAt, UUID apiKeyId, UserView user,
            SampleData sampleData) {}

    /** The local days of generated sample payments (sandbox only, ADR 0024), so the dashboard can label them. */
    public record SampleData(LocalDate firstDay, LocalDate lastDay, long seed) {}

    private final ApiKeyRepository keys;
    private final UserRepository users;
    private final SampleHistoryRepository samples;

    public MerchantController(ApiKeyRepository keys, UserRepository users, SampleHistoryRepository samples) {
        this.keys = keys;
        this.users = users;
        this.samples = samples;
    }

    @GetMapping("/merchant")
    public MerchantView current(@RequestAttribute(CurrentMerchant.ATTRIBUTE) Merchant merchant,
            @Parameter(hidden = true) @RequestAttribute(CurrentMerchant.CALLER) CurrentMerchant.Caller caller) {
        SampleData sample = samples.find(merchant.id())
                .map(h -> new SampleData(h.firstDay(), h.lastDay(), h.seed()))
                .orElse(null);
        return switch (caller) {
            case CurrentMerchant.Caller.ApiKey key -> {
                UUID keyId = keys.idByHash(key.hash()).orElseThrow(PaymentException::apiKeyRejected);
                yield new MerchantView(merchant.id(), merchant.name(), merchant.ledgerAccountId(), merchant.createdAt(), keyId, null, sample);
            }
            case CurrentMerchant.Caller.User user -> {
                var found = users.findById(user.userId()).orElseThrow(PaymentException::sessionRejected);
                yield new MerchantView(merchant.id(), merchant.name(), merchant.ledgerAccountId(), merchant.createdAt(), null,
                        UserView.of(found), sample);
            }
        };
    }
}
