package dev.vintem.wallet.pix;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Per-Pix limit in minor units. */
@ConfigurationProperties("vintem.wallet.pix")
public record PixProperties(long maxTransferMinor) {}
