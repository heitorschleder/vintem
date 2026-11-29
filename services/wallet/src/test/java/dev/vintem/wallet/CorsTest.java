package dev.vintem.wallet;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

/** The app runs in a browser on another localhost port (flutter web), so the API answers CORS. */
class CorsTest extends WalletTestBase {

    @Test
    void preflightFromLocalhostIsAllowed() {
        var response = preflight("http://localhost:5555");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        HttpHeaders headers = response.getHeaders();
        assertThat(headers.getAccessControlAllowOrigin()).isEqualTo("http://localhost:5555");
        assertThat(headers.getAccessControlAllowMethods()).contains(HttpMethod.POST);
        assertThat(headers.getAccessControlAllowHeaders())
                .map(String::toLowerCase)
                .contains("authorization", "content-type", "idempotency-key");
    }

    @Test
    void preflightFromAnotherOriginIsRejected() {
        var response = preflight("http://evil.example");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(response.getHeaders().getAccessControlAllowOrigin()).isNull();
    }

    @Test
    void unauthenticatedResponseIsReadableByTheApp() {
        var headers = new HttpHeaders();
        headers.setOrigin("http://localhost:5555");

        var response = http.exchange("/me", HttpMethod.GET, new HttpEntity<>(headers), JsonNode.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(response.getHeaders().getAccessControlAllowOrigin()).isEqualTo("http://localhost:5555");
    }

    @Test
    void retryHeadersAreExposedToTheApp() {
        var headers = new HttpHeaders();
        headers.setOrigin("http://localhost:5555");

        var response = http.exchange("/actuator/health", HttpMethod.GET, new HttpEntity<>(headers), String.class);

        assertThat(response.getHeaders().getAccessControlExposeHeaders())
                .map(String::toLowerCase)
                .contains("retry-after", "idempotent-replayed");
    }

    private ResponseEntity<String> preflight(String origin) {
        var headers = new HttpHeaders();
        headers.setOrigin(origin);
        headers.setAccessControlRequestMethod(HttpMethod.POST);
        headers.set(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "authorization,content-type,idempotency-key");
        return http.exchange("/pix/transfers", HttpMethod.OPTIONS, new HttpEntity<>(headers), String.class);
    }
}
