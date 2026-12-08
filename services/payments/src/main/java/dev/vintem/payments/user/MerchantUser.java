package dev.vintem.payments.user;

import java.time.Instant;
import java.util.UUID;

/** A person who signs in to the dashboard for one merchant. */
public record MerchantUser(UUID id, UUID merchantId, String email, String name, Role role, Instant createdAt) {}
