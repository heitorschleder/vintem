package dev.vintem.wallet.pix;

import dev.vintem.wallet.error.WalletException;
import dev.vintem.wallet.holder.HolderRepository;
import dev.vintem.wallet.holder.PixKey;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** Who receives a Pix sent to a key, shown before the sender confirms. Only the masked CPF is revealed. */
@RestController
public class PixKeyController {

    public record KeyLookup(String key, String type, String name, String maskedDocument) {}

    private final HolderRepository holders;

    public PixKeyController(HolderRepository holders) {
        this.holders = holders;
    }

    @GetMapping("/pix/keys/{key}")
    public KeyLookup lookup(@PathVariable String key) {
        String normalized = PixKey.normalize(key);
        var owner = holders.findByKey(normalized).orElseThrow(() -> WalletException.pixKeyNotFound(normalized));
        return new KeyLookup(owner.key(), owner.type(), owner.holder().name(), owner.holder().maskedDocument());
    }
}
