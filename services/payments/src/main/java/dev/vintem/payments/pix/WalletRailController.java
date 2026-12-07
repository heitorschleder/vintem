package dev.vintem.payments.pix;

import dev.vintem.payments.error.PaymentException;
import dev.vintem.payments.payment.WalletChargeService;
import io.swagger.v3.oas.annotations.Hidden;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Service-to-service API for the wallet: read a Pix charge by txid and pay it from a holder's wallet
 * (ADR 0019). Guarded by a shared token ({@code PAYMENTS_WALLET_RAIL_TOKEN}); with no token configured
 * the API does not exist. Hidden from the OpenAPI document: it is not part of the merchant API.
 */
@Hidden
@RestController
@RequestMapping("/wallet-rail/pix/charges/{txid}")
public class WalletRailController {

    public record PayRequest(@NotNull UUID payerAccountId, @NotBlank @Size(max = 100) String payerReference) {}

    private final WalletChargeService charges;
    private final byte[] token;

    public WalletRailController(WalletChargeService charges, WalletRailProperties properties) {
        this.charges = charges;
        this.token = properties.token() == null ? new byte[0] : properties.token().getBytes(StandardCharsets.UTF_8);
    }

    @GetMapping
    public WalletChargeService.Charge charge(@RequestHeader(name = "X-Wallet-Rail-Token", required = false) String token,
            @PathVariable String txid) {
        authorize(token);
        return charges.charge(txid);
    }

    @PostMapping("/payments")
    public WalletChargeService.Paid pay(@RequestHeader(name = "X-Wallet-Rail-Token", required = false) String token,
            @PathVariable String txid, @Valid @RequestBody PayRequest request) {
        authorize(token);
        return charges.pay(txid, request.payerAccountId(), request.payerReference());
    }

    private void authorize(String presented) {
        if (token.length == 0) {
            throw PaymentException.notFound("no such endpoint");
        }
        if (presented == null || !MessageDigest.isEqual(token, presented.getBytes(StandardCharsets.UTF_8))) {
            throw PaymentException.unauthenticated("X-Wallet-Rail-Token is missing or wrong");
        }
    }
}
