package dev.vintem.payments.ledger;

import java.util.UUID;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** Where the ledger lives and which of its accounts the sandbox rails settle through. */
@ConfigurationProperties("vintem.payments.ledger")
public record LedgerProperties(String baseUrl, UUID cardClearingAccount, UUID pixClearingAccount) {}
