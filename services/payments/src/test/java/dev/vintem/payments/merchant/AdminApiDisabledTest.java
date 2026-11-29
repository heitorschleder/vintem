package dev.vintem.payments.merchant;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import dev.vintem.payments.PaymentsTestBase;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.TestPropertySource;

/** Without a configured admin token the admin API does not exist. */
@TestPropertySource(properties = "vintem.payments.admin-token=")
class AdminApiDisabledTest extends PaymentsTestBase {

    @Autowired
    TestRestTemplate http;

    @Test
    void adminApiAnswers404() {
        var headers = new HttpHeaders();
        headers.set("X-Admin-Token", "");
        var response = http.postForEntity("/admin/merchants",
                new HttpEntity<>(Map.of("name", "X", "ledgerAccountId", UUID.randomUUID().toString()), headers),
                JsonNode.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }
}
