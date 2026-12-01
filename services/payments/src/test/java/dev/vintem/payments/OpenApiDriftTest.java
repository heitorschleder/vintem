package dev.vintem.payments;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

/**
 * The committed {@code docs/openapi/payments.json} is the contract other repos read (the SDK, Prosa's
 * corpus). This test fails the build when the served document no longer matches it;
 * {@code ./gradlew :services:payments:updateOpenApi} rewrites the file (ADR 0016).
 */
class OpenApiDriftTest extends PaymentsTestBase {

    static final String UPDATE_COMMAND = "./gradlew :services:payments:updateOpenApi";

    @Autowired
    TestRestTemplate http;

    @Test
    void committedDocumentMatchesTheServedOne() throws Exception {
        ResponseEntity<String> response = http.getForEntity("/v3/api-docs", String.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        String served = response.getBody().strip() + "\n";
        Path file = Path.of(System.getProperty("vintem.openapi.file", "../../docs/openapi/payments.json"));

        if (Boolean.getBoolean("vintem.openapi.update")) {
            Files.createDirectories(file.getParent());
            Files.writeString(file, served, StandardCharsets.UTF_8);
            return;
        }

        assertThat(file).as("docs/openapi/payments.json is missing. Run " + UPDATE_COMMAND + " and commit the file.")
                .exists();
        var json = new ObjectMapper();
        List<String> differences = OpenApiSnapshot.differences(json.readTree(file.toFile()), json.readTree(served));
        assertThat(differences).as("docs/openapi/payments.json is out of date (%d differences: %s). Run %s and commit"
                + " the file.", differences.size(), differences.subList(0, Math.min(10, differences.size())),
                UPDATE_COMMAND).isEmpty();
    }
}
