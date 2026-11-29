package dev.vintem.payments.risk;

import java.time.Instant;
import java.util.UUID;

/** What the rules know about a card payment attempt before the processor sees it. */
public record RiskContext(UUID merchantId, long amountMinor, String cardFingerprint, Instant now) {}
