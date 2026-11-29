package dev.vintem.ledger.entry;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.util.UUID;

public record PostingRequest(
        @NotNull UUID accountId,
        @NotNull Direction direction,
        long amountMinor,
        @NotNull @Pattern(regexp = "^[A-Z]{3}$", message = "must be an ISO 4217 code such as BRL") String currency) {}
