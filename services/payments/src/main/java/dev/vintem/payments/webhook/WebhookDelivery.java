package dev.vintem.payments.webhook;

import java.util.UUID;

/** A claimed delivery with what the sender needs. {@code attempts} already counts the attempt being made. */
record WebhookDelivery(UUID id, UUID eventId, String eventType, String payload, int attempts, String url, String secret) {}
