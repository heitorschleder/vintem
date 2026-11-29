package dev.vintem.ledger.entry;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record JournalEntry(UUID id, String description, Instant createdAt, List<Posting> postings) {}
