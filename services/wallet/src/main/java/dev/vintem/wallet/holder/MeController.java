package dev.vintem.wallet.holder;

import dev.vintem.wallet.ledger.LedgerClient;
import dev.vintem.wallet.session.CurrentHolder;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class MeController {

    public record Key(String key, String type) {}

    public record Me(UUID id, String name, String document, long balanceMinor, String currency, List<Key> pixKeys) {}

    private final HolderRepository holders;
    private final LedgerClient ledger;

    public MeController(HolderRepository holders, LedgerClient ledger) {
        this.holders = holders;
        this.ledger = ledger;
    }

    /** Profile, balance (read from the ledger on every call) and Pix keys of the signed-in holder. */
    @GetMapping("/me")
    public Me me(@RequestAttribute(CurrentHolder.ATTRIBUTE) Holder holder) {
        var account = ledger.account(holder.ledgerAccountId());
        List<Key> keys = holders.keysOf(holder.id()).stream().map(k -> new Key(k.key(), k.type())).toList();
        return new Me(holder.id(), holder.name(), holder.document(), account.balanceMinor(), account.currency(), keys);
    }
}
