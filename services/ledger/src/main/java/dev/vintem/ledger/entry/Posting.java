package dev.vintem.ledger.entry;

import java.util.UUID;

public record Posting(
        long seq, UUID accountId, Direction direction, long amountMinor, String currency, long balanceAfterMinor) {}
