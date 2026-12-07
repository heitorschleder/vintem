package dev.vintem.wallet.payments;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Where payments' wallet rail lives (ADR 0019), the token it expects, and the Pix key payments writes
 * into its merchant charges: a code with that key is a charge to pay, not a holder to send to.
 */
@ConfigurationProperties("vintem.wallet.payments")
public record PaymentsProperties(String baseUrl, String token, String pixKey) {}
