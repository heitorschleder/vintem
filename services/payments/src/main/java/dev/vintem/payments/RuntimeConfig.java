package dev.vintem.payments;

import io.github.heitorschleder.reliability.autoconfigure.ReliabilityScheduler;
import java.time.Clock;
import java.time.Duration;
import java.time.temporal.ChronoUnit;
import java.util.List;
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

    /** Background jobs (pending-operation resumer, webhook dispatcher). Tests turn them off and drive the jobs directly. */
    @Configuration
    @EnableScheduling
    @ConditionalOnProperty(name = "vintem.payments.scheduling.enabled", havingValue = "true", matchIfMissing = true)
    static class Jobs {}

    /**
     * The same switch stops the outbox starter's own scheduler (relay and cleanup). The relay bean stays, so tests
     * call {@code OutboxRelay.publishBatch()} or {@code drain()} themselves.
     */
    @Configuration
    @ConditionalOnProperty(name = "vintem.payments.scheduling.enabled", havingValue = "false")
    static class NoOutboxJobs {
        @Bean
        ReliabilityScheduler reliabilityScheduler() {
            return new ReliabilityScheduler(List.of());
        }
    }
}
