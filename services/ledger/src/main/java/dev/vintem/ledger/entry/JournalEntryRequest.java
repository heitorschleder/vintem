package dev.vintem.ledger.entry;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;

/**
 * {@code occurredAt} backdates the entry: it becomes the entry's date in statements. Accepted only when
 * {@code vintem.ledger.backdated-entries} is on (the sandbox's sample history, ADR 0024); null means now.
 */
public record JournalEntryRequest(
        @NotBlank @Size(max = 500) String description,
        @NotNull @Size(min = 2, max = 100) List<@Valid @NotNull PostingRequest> postings,
        Instant occurredAt) {

    public JournalEntryRequest(String description, List<PostingRequest> postings) {
        this(description, postings, null);
    }
}
