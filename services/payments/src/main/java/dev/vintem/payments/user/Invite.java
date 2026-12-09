package dev.vintem.payments.user;

import java.time.Instant;
import java.util.UUID;

/** A pending invitation for {@code email} to join a merchant's dashboard with {@code role}. */
public record Invite(UUID id, UUID merchantId, String email, Role role, Instant createdAt, Instant expiresAt) {}
