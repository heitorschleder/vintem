package dev.vintem.wallet.pix;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/** A Pix to the holder of {@code key}. The per-Pix limit is checked by {@link TransferService}. */
public record CreateTransferRequest(
        @NotBlank @Size(max = 100) String key,
        @NotNull @Positive Long amountMinor,
        @Size(max = 140) String description) {}
