package dev.vintem.payments.sample;

import java.time.ZoneId;
import java.util.UUID;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * The sandbox's sample history (ADR 0024). Off by default; compose turns it on and names the sample merchant
 * to fill at startup. {@code seed} reproduces an earlier run; null picks a random one.
 */
@ConfigurationProperties("vintem.payments.sample-history")
public record SampleHistoryProperties(
        boolean enabled,
        UUID startupMerchant,
        Long seed,
        @DefaultValue("America/Sao_Paulo") ZoneId timeZone) {}
