package dev.vintem.payments.risk;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Thresholds and weights of the card risk rules ({@code vintem.payments.risk} in payments.yml). The
 * fingerprint key under the same prefix is read by {@link CardFingerprint} only.
 */
@ConfigurationProperties("vintem.payments.risk")
public record RiskProperties(
        int declineScore,
        long highAmountMinor,
        int highAmountScore,
        int velocityMax,
        Duration velocityWindow,
        int velocityScore,
        int declinesMax,
        Duration declinesWindow,
        int declinesScore,
        int blockedCardScore) {}
