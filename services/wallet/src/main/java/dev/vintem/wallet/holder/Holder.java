package dev.vintem.wallet.holder;

import java.util.UUID;

/** An account holder: a person with a wallet account in the ledger. */
public record Holder(UUID id, String name, String document, UUID ledgerAccountId) {

    /** CPF as shown to other people, the way Brazilian banks show it: {@code ***.444.777-**} (digits 4 to 9). */
    public String maskedDocument() {
        return "***." + document.substring(3, 6) + "." + document.substring(6, 9) + "-**";
    }
}
