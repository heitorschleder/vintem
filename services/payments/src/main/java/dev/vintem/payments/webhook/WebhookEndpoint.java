package dev.vintem.payments.webhook;

import java.time.Instant;
import java.util.UUID;

public record WebhookEndpoint(UUID id, UUID merchantId, String url, String secret, boolean enabled, Instant createdAt) {}
