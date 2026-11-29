package dev.vintem.payments.risk;

/** One rule that fired: its name, the points it adds and a sentence a merchant can read. */
public record RiskSignal(String rule, int score, String reason) {}
