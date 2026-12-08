package dev.vintem.payments.merchant;

import dev.vintem.payments.error.PaymentException;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Operator API for onboarding merchants, guarded by a shared token ({@code PAYMENTS_ADMIN_TOKEN}).
 * With no token configured the API does not exist.
 */
@RestController
@Tag(name = "Operator", description = "Onboard merchants. Needs the operator token.")
public class AdminController {

    /** @param ownerEmail optional: the response then carries an invite link for the merchant's first dashboard owner */
    public record CreateMerchantRequest(@NotBlank @Size(max = 200) String name, @NotNull UUID ledgerAccountId,
            @Email @Size(max = 254) String ownerEmail) {}

    private final MerchantService merchants;
    private final byte[] adminToken;

    public AdminController(MerchantService merchants, @Value("${vintem.payments.admin-token:}") String adminToken) {
        this.merchants = merchants;
        this.adminToken = adminToken.getBytes(StandardCharsets.UTF_8);
    }

    @PostMapping("/admin/merchants")
    @ResponseStatus(HttpStatus.CREATED)
    public MerchantService.CreatedMerchant create(@Parameter(hidden = true) @RequestHeader(name = "X-Admin-Token", required = false) String token,
            @Valid @RequestBody CreateMerchantRequest request) {
        authorize(token);
        return merchants.create(request.name(), request.ledgerAccountId(),
                request.ownerEmail() == null || request.ownerEmail().isBlank() ? null : request.ownerEmail());
    }

    private void authorize(String token) {
        if (adminToken.length == 0) {
            throw PaymentException.notFound("no such endpoint");
        }
        if (token == null || !MessageDigest.isEqual(adminToken, token.getBytes(StandardCharsets.UTF_8))) {
            throw PaymentException.unauthenticated("X-Admin-Token is missing or wrong");
        }
    }
}
