package dev.vintem.payments;

import java.time.Clock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration
public class SchedulingConfig {

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    /** Background jobs (outbox relay, pending-operation resumer). Tests turn them off and drive the jobs directly. */
    @Configuration
    @EnableScheduling
    @ConditionalOnProperty(name = "vintem.payments.scheduling.enabled", havingValue = "true", matchIfMissing = true)
    static class Jobs {}
}
