package dev.vintem.wallet.statement;

import java.time.Instant;
import java.util.UUID;

/**
 * One movement on the holder's wallet. {@code counterpartyName} is set for Pix between holders and
 * for merchant charges the holder paid (CHARGE_PAID); other movements carry the ledger description as
 * their title.
 */
public record StatementLine(
        long seq,
        UUID entryId,
        Kind kind,
        String title,
        String counterpartyName,
        Direction direction,
        long amountMinor,
        long balanceAfterMinor,
        Instant createdAt) {

    public enum Kind { PIX_SENT, PIX_RECEIVED, CHARGE_PAID, OTHER }

    public enum Direction { IN, OUT }
}
