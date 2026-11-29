package dev.vintem.ledger.account;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record CreateAccountRequest(
        @NotNull
        @Pattern(
                regexp = "^[a-z0-9][a-z0-9:._-]{2,99}$",
                message = "must be 3-100 chars of lowercase letters, digits, ':', '.', '_' or '-'")
        String code,
        @NotBlank @Size(max = 200) String name,
        @NotNull AccountType type,
        @NotNull @Pattern(regexp = "^[A-Z]{3}$", message = "must be an ISO 4217 code such as BRL") String currency,
        Boolean allowNegative) {}
