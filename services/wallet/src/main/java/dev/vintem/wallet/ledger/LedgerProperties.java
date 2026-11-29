package dev.vintem.wallet.ledger;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("vintem.wallet.ledger")
public record LedgerProperties(String baseUrl) {}
