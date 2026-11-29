package dev.vintem.wallet.holder;

import static dev.vintem.wallet.WalletApi.problem;
import static dev.vintem.wallet.WalletApi.problemType;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import dev.vintem.wallet.WalletTestBase;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.web.client.RestClientCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;

@Import(MeApiTest.Outage.class)
class MeApiTest extends WalletTestBase {

    static final AtomicBoolean LEDGER_DOWN = new AtomicBoolean();

    @TestConfiguration
    static class Outage {
        @Bean
        RestClientCustomizer ledgerOutage() {
            return builder -> builder.requestInterceptor((request, body, execution) -> {
                if (LEDGER_DOWN.get()) {
                    throw new IOException("ledger down (test)");
                }
                return execution.execute(request, body);
            });
        }
    }

    @AfterEach
    void ledgerBack() {
        LEDGER_DOWN.set(false);
    }

    @Test
    void meShowsProfileBalanceAndKeys() {
        JsonNode me = as(BRUNO_DOCUMENT).get("/me").getBody();

        assertThat(me.get("name").asText()).isEqualTo("Bruno Souza");
        assertThat(me.get("document").asText()).isEqualTo(BRUNO_DOCUMENT);
        assertThat(me.get("currency").asText()).isEqualTo("BRL");
        assertThat(me.get("balanceMinor").asLong()).isEqualTo(ledgerBalance(BRUNO_ACCOUNT));
        List<String> keys = new ArrayList<>();
        me.get("pixKeys").forEach(k -> keys.add(k.get("type").asText() + ":" + k.get("key").asText()));
        assertThat(keys).containsExactly(
                "CPF:11144477735",
                "EMAIL:bruno.souza@example.com",
                "PHONE:+5521987650002",
                "RANDOM:b7e4d2a1-5c3f-4a8e-9d6b-1e2f3a4b5c6d");
    }

    @Test
    void ledgerDownIs503() {
        var bruno = as(BRUNO_DOCUMENT);
        LEDGER_DOWN.set(true);

        var response = bruno.get("/me");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(response.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isEqualTo("2");
        assertThat(problemType(response)).isEqualTo(problem("ledger-unavailable"));
    }
}
