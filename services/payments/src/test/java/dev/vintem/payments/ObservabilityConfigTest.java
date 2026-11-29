package dev.vintem.payments;

import static org.assertj.core.api.Assertions.assertThat;

import io.micrometer.observation.Observation;
import org.junit.jupiter.api.Test;
import org.springframework.http.server.observation.ServerRequestObservationContext;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class ObservabilityConfigTest {

    private final io.micrometer.observation.ObservationPredicate predicate = new ObservabilityConfig().skipNoise();

    @Test
    void dropsScheduledJobPolling() {
        assertThat(predicate.test("tasks.scheduled.execution", new Observation.Context())).isFalse();
    }

    @Test
    void dropsActuatorRequestsAndKeepsApiRequests() {
        assertThat(predicate.test("http.server.requests", server("/actuator/prometheus"))).isFalse();
        assertThat(predicate.test("http.server.requests", server("/payments/card"))).isTrue();
    }

    @Test
    void keepsEverythingElse() {
        assertThat(predicate.test("spring.kafka.listener", new Observation.Context())).isTrue();
    }

    private static ServerRequestObservationContext server(String uri) {
        return new ServerRequestObservationContext(new MockHttpServletRequest("GET", uri), new MockHttpServletResponse());
    }
}
