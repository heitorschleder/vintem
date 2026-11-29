package dev.vintem.payments.merchant;

import java.time.Instant;
import java.util.UUID;

/** A tenant of the payments API. Its balance lives in {@code ledgerAccountId}. */
public record Merchant(UUID id, String name, UUID ledgerAccountId, Instant createdAt) {}
