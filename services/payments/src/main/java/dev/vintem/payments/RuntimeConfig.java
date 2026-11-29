package dev.vintem.payments;

import java.time.Clock;
import java.time.Duration;
import java.time.temporal.ChronoUnit;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration
public class RuntimeConfig {

    /** Microsecond ticks match Postgres timestamps, so a stored response and a later GET agree. */
    @Bean
    Clock clock() {
        return Clock.tick(Clock.systemUTC(), Duration.of(1, ChronoUnit.MICROS));
    }

    /** Background jobs (outbox relay, pending-operation resumer). Tests turn them off and drive the jobs directly. */
    @Configuration
    @EnableScheduling
    @ConditionalOnProperty(name = "vintem.payments.scheduling.enabled", havingValue = "true", matchIfMissing = true)
    static class Jobs {}
}
