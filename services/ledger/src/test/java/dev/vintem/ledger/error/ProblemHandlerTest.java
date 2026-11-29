package dev.vintem.ledger.error;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;

class ProblemHandlerTest {

    @Test
    void unexpectedErrorsBecomeProblemJsonWithoutInternals() {
        ResponseEntity<ProblemDetail> response =
                new ProblemHandler().handleUnexpected(new IllegalStateException("connection to 10.0.0.5 refused"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(response.getBody().getType()).isEqualTo(URI.create("https://vintem.dev/problems/internal"));
        assertThat(response.getBody().getDetail()).doesNotContain("10.0.0.5");
    }
}
