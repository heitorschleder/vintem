package dev.vintem.wallet.pix;

import dev.vintem.pix.BrCode;
import dev.vintem.wallet.error.WalletException;
import dev.vintem.wallet.holder.Holder;
import dev.vintem.wallet.holder.HolderRepository;
import dev.vintem.wallet.holder.PixKey;
import dev.vintem.wallet.payments.PaymentsClient;
import dev.vintem.wallet.session.CurrentHolder;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Pix copy-and-paste codes: a static BR Code to receive into the holder's own key, and reading a
 * pasted code to see who it pays before sending: another holder, or a merchant's charge (ADR 0019).
 */
@RestController
@RequestMapping("/pix/codes")
public class PixCodeController {

    /** Merchant city written into every code; the sandbox has one. */
    static final String CITY = "SAO PAULO";

    public record CreateCodeRequest(@Size(max = 100) String key, @Positive Long amountMinor) {}

    public record Code(String copyPaste, String key) {}

    public record ReadCodeRequest(@NotBlank @Size(max = 512) String copyPaste) {}

    public record Recipient(String name, String maskedDocument) {}

    /** TRANSFER: a holder's code, paid with {@code POST /pix/transfers}. CHARGE: a merchant's, paid with {@code POST /pix/charge-payments}. */
    public enum Kind { TRANSFER, CHARGE }

    /** A merchant's Pix charge as payments knows it; {@code status} PENDING is the only payable one. */
    public record ChargeView(String txid, String merchantName, long amountMinor, String status, Instant expiresAt) {}

    /** {@code recipient} is set for a TRANSFER, {@code charge} for a CHARGE. */
    public record ReadCode(Kind kind, String key, Long amountMinor, Recipient recipient, ChargeView charge) {}

    private final HolderRepository holders;
    private final PixProperties properties;
    private final ChargeCodes charges;

    public PixCodeController(HolderRepository holders, PixProperties properties, ChargeCodes charges) {
        this.holders = holders;
        this.properties = properties;
        this.charges = charges;
    }

    /** A code that pays the holder; the key defaults to their random key, the amount to "payer chooses". */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Code create(@RequestAttribute(CurrentHolder.ATTRIBUTE) Holder holder, @Valid @RequestBody CreateCodeRequest request) {
        if (request.amountMinor() != null && request.amountMinor() > properties.maxTransferMinor()) {
            throw WalletException.limitExceeded(properties.maxTransferMinor());
        }
        var keys = holders.keysOf(holder.id());
        String key;
        if (request.key() == null) {
            key = keys.stream().filter(k -> k.type().equals("RANDOM")).findFirst()
                    .orElseThrow(() -> WalletException.validation("you have no random Pix key; pass one of your keys"))
                    .key();
        } else {
            String wanted = PixKey.normalize(request.key());
            key = keys.stream().map(PixKey::key).filter(wanted::equals).findFirst()
                    .orElseThrow(() -> WalletException.validation("key must be one of your own Pix keys"));
        }
        return new Code(BrCode.staticPayload(key, holder.name(), CITY, request.amountMinor()), key);
    }

    @PostMapping("/read")
    public ReadCode read(@Valid @RequestBody ReadCodeRequest request) {
        BrCode.Parsed parsed;
        try {
            parsed = BrCode.parse(request.copyPaste().strip());
        } catch (IllegalArgumentException e) {
            throw WalletException.invalidPixCode(e.getMessage());
        }
        String key = PixKey.normalize(parsed.key());
        if (charges.isCharge(parsed)) {
            PaymentsClient.Charge charge = charges.lookUp(parsed);
            checkLimit(charge.amountMinor());
            return new ReadCode(Kind.CHARGE, key, charge.amountMinor(), null, new ChargeView(charge.txid(),
                    charge.merchantName(), charge.amountMinor(), charge.status(), charge.expiresAt()));
        }
        if (parsed.amountMinor() != null) {
            checkLimit(parsed.amountMinor());
        }
        Holder recipient = holders.findByKey(key).orElseThrow(() -> WalletException.pixKeyNotFound(key)).holder();
        return new ReadCode(Kind.TRANSFER, key, parsed.amountMinor(), new Recipient(recipient.name(), recipient.maskedDocument()), null);
    }

    private void checkLimit(long amountMinor) {
        if (amountMinor > properties.maxTransferMinor()) {
            throw WalletException.limitExceeded(properties.maxTransferMinor());
        }
    }
}
