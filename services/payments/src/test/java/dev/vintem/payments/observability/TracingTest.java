package dev.vintem.payments.observability;

import static org.assertj.core.api.Assertions.assertThat;

import dev.vintem.payments.ObservabilityTestBase;
import dev.vintem.payments.PaymentsApi;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.sdk.trace.data.SpanData;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;

class TracingTest extends ObservabilityTestBase {

    @Autowired
    TestRestTemplate http;

    @Test
    void aCaptureIsOneTraceFromTheRequestToTheLedger() {
        var api = new PaymentsApi(http);
        UUID id = api.captured(1500);

        SpanData capture = awaitSpan(s -> s.getKind() == SpanKind.SERVER
                && "/payments/{id}/capture".equals(attribute(s, "uri"))
                && attribute(s, "http.url").contains(id.toString()));
        SpanData ledgerCall = awaitSpan(s -> s.getTraceId().equals(capture.getTraceId())
                && s.getKind() == SpanKind.CLIENT
                && "/journal-entries".equals(attribute(s, "uri")));
        assertThat(ledgerCall.getParentSpanContext().isValid()).isTrue();
    }

    @Test
    void actuatorRequestsAreNotTraced() {
        assertThat(http.getForEntity("/actuator/health", String.class).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(http.getForEntity("/actuator/prometheus", String.class).getStatusCode()).isEqualTo(HttpStatus.OK);
        var api = new PaymentsApi(http);
        api.get("/payments?limit=1");
        awaitSpan(s -> s.getKind() == SpanKind.SERVER && "/payments".equals(attribute(s, "uri")));

        assertThat(spans.getFinishedSpanItems())
                .noneMatch(s -> s.getKind() == SpanKind.SERVER && String.valueOf(attribute(s, "uri")).startsWith("/actuator"));
    }

    @Test
    void prometheusEndpointIsExposed() {
        var response = http.getForEntity("/actuator/prometheus", String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).contains("http_server_requests_seconds_bucket");
    }
}
