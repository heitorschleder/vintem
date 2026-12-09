package dev.vintem.payments;

import io.micrometer.common.KeyValue;
import io.micrometer.observation.ObservationPredicate;
import java.util.regex.Pattern;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.server.observation.DefaultServerRequestObservationConvention;
import org.springframework.http.server.observation.ServerRequestObservationContext;
import org.springframework.http.server.observation.ServerRequestObservationConvention;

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

    private static final Pattern INVITE_TOKEN = Pattern.compile("/invites/[^/?]+");

    /**
     * Invite links carry their credential in the path ({@code /invites/vi_...}). The database keeps only its
     * hash (ADR 0021), so the {@code http.url} of request spans shows {@code /invites/{token}} instead.
     */
    @Bean
    ServerRequestObservationConvention redactInviteTokens() {
        return new DefaultServerRequestObservationConvention() {
            @Override
            protected KeyValue httpUrl(ServerRequestObservationContext context) {
                KeyValue url = super.httpUrl(context);
                return KeyValue.of(url.getKey(), INVITE_TOKEN.matcher(url.getValue()).replaceAll("/invites/{token}"));
            }
        };
    }
}
