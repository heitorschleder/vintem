package dev.vintem.wallet;

import java.time.Clock;
import java.time.Duration;
import java.time.temporal.ChronoUnit;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

@Configuration
public class RuntimeConfig {

    /** Microsecond ticks match Postgres timestamps, so a stored response and a later GET agree. */
    @Bean
    Clock clock() {
        return Clock.tick(Clock.systemUTC(), Duration.of(1, ChronoUnit.MICROS));
    }

    @Bean
    BCryptPasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    /** Background jobs (pending-transfer resumer). Tests turn them off and drive the jobs directly. */
    @Configuration
    @EnableScheduling
    @ConditionalOnProperty(name = "vintem.wallet.scheduling.enabled", havingValue = "true", matchIfMissing = true)
    static class Jobs {}
}
