package dev.vintem.payments.pix;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Shared token the wallet service sends on the wallet rail (ADR 0019). Empty turns the rail off. */
@ConfigurationProperties("vintem.payments.wallet-rail")
public record WalletRailProperties(String token) {}
