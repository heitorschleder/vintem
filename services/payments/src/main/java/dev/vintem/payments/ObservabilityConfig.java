package dev.vintem.payments;

import io.micrometer.observation.ObservationPredicate;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.server.observation.ServerRequestObservationContext;

@Configuration
class ObservabilityConfig {

    /**
     * Keeps Prometheus scrapes and health checks (every few seconds) and the polling of scheduled
     * jobs out of the traces and request metrics. Scheduled work that does something opens its own
     * span (outbox.publish, webhook.send).
     */
    @Bean
    ObservationPredicate skipNoise() {
        return (name, context) -> {
            if (context instanceof ServerRequestObservationContext request) {
                return !request.getCarrier().getRequestURI().startsWith("/actuator");
            }
            return !name.equals("tasks.scheduled.execution");
        };
    }
}
