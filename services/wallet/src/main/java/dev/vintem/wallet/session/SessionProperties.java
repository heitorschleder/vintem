package dev.vintem.wallet.session;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("vintem.wallet")
public record SessionProperties(Duration sessionTtl, int maxFailedSignIns, Duration lockout) {}
