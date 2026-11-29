package dev.vintem.payments.pix;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Receiver data written into every sandbox BR Code. */
@ConfigurationProperties("vintem.payments.pix")
public record PixProperties(String key, String merchantName, String city) {}
