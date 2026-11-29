package dev.vintem.ledger.entry;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

public record JournalEntryRequest(
        @NotBlank @Size(max = 500) String description,
        @NotNull @Size(min = 2, max = 100) List<@Valid @NotNull PostingRequest> postings) {}
