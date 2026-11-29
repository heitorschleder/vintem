package dev.vintem.payments.idempotency;

/** A response as first sent for an idempotency key; {@code replayed} marks a repeat delivery. */
public record IdempotentResponse(int status, String body, boolean replayed) {}
