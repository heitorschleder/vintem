package dev.vintem.wallet.holder;

import java.util.UUID;

/** An account holder: a person with a wallet account in the ledger. */
public record Holder(UUID id, String name, String document, UUID ledgerAccountId) {}
