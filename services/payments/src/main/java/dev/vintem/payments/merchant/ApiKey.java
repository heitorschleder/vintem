package dev.vintem.payments.merchant;

import java.time.Instant;
import java.util.UUID;

/** A stored API key: never the key itself, only its last four characters. */
public record ApiKey(UUID id, UUID merchantId, String label, String hint, Instant createdAt, Instant lastUsedAt,
        Instant revokedAt) {}
