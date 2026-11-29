package dev.vintem.wallet.pix;

import dev.vintem.pix.BrCode;
import dev.vintem.wallet.error.WalletException;
import dev.vintem.wallet.holder.Holder;
import dev.vintem.wallet.holder.HolderRepository;
import dev.vintem.wallet.holder.PixKey;
import dev.vintem.wallet.session.CurrentHolder;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Pix copy-and-paste codes (static BR Codes): one to receive into the holder's own key, and reading
 * a pasted code to see who it pays before sending.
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

    public record ReadCode(String key, Long amountMinor, Recipient recipient) {}

    private final HolderRepository holders;
    private final PixProperties properties;

    public PixCodeController(HolderRepository holders, PixProperties properties) {
        this.holders = holders;
        this.properties = properties;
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
        if (parsed.amountMinor() != null && parsed.amountMinor() > properties.maxTransferMinor()) {
            throw WalletException.limitExceeded(properties.maxTransferMinor());
        }
        String key = PixKey.normalize(parsed.key());
        Holder recipient = holders.findByKey(key).orElseThrow(() -> WalletException.pixKeyNotFound(key)).holder();
        return new ReadCode(key, parsed.amountMinor(), new Recipient(recipient.name(), recipient.maskedDocument()));
    }
}
