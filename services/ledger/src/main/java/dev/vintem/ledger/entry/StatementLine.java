package dev.vintem.ledger.entry;

import java.time.Instant;
import java.util.UUID;

public record StatementLine(
        long seq,
        UUID entryId,
        String description,
        Direction direction,
        long amountMinor,
        String currency,
        long balanceAfterMinor,
        Instant createdAt) {}
