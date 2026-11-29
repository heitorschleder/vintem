package dev.vintem.ledger.account;

import dev.vintem.ledger.entry.Direction;
import java.time.Instant;
import java.util.UUID;

/** An account and its balance, expressed in minor units on the account's normal side. */
public record Account(
        UUID id,
        String code,
        String name,
        AccountType type,
        String currency,
        boolean allowNegative,
        long balanceMinor,
        Instant createdAt) {

    /** Balance after applying one posting; throws ArithmeticException on overflow. */
    public long balanceAfter(Direction direction, long amountMinor) {
        return direction == type.normalSide()
                ? Math.addExact(balanceMinor, amountMinor)
                : Math.subtractExact(balanceMinor, amountMinor);
    }

    public Account withBalance(long newBalanceMinor) {
        return new Account(id, code, name, type, currency, allowNegative, newBalanceMinor, createdAt);
    }
}
