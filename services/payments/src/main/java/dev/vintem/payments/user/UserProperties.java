package dev.vintem.payments.user;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Dashboard users (ADR 0021).
 *
 * @param sessionTtl       how long a signed-in session lasts
 * @param inviteTtl        how long an invite link can be accepted
 * @param maxFailedSignIns failures in a row that lock an e-mail address
 * @param lockout          how long a locked address stays locked
 * @param bcryptStrength   BCrypt cost for user passwords
 */
@ConfigurationProperties("vintem.payments.users")
public record UserProperties(Duration sessionTtl, Duration inviteTtl, int maxFailedSignIns, Duration lockout,
        int bcryptStrength) {}
