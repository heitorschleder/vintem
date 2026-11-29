package dev.vintem.wallet.pix;

import static dev.vintem.wallet.WalletApi.key;
import static dev.vintem.wallet.WalletApi.problem;
import static dev.vintem.wallet.WalletApi.problemType;
import static org.assertj.core.api.Assertions.assertThat;

import dev.vintem.wallet.WalletApi;
import dev.vintem.wallet.WalletTestBase;
import java.io.IOException;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.web.client.RestClientCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;

@Import(TransferLedgerOutageTest.Outage.class)
class TransferLedgerOutageTest extends WalletTestBase {

    static final AtomicBoolean LEDGER_DOWN = new AtomicBoolean();

    /** Fails every ledger journal-entry post at the connection level while {@link #LEDGER_DOWN} is set. */
    @TestConfiguration
    static class Outage {
        @Bean
        RestClientCustomizer ledgerOutage() {
            return builder -> builder.requestInterceptor((request, body, execution) -> {
                if (LEDGER_DOWN.get() && request.getURI().getPath().equals("/journal-entries")) {
                    throw new IOException("ledger down (test)");
                }
                return execution.execute(request, body);
            });
        }
    }

    @Autowired
    PendingTransferResumer resumer;

    TestHolder sender;
    TestHolder recipient;
    WalletApi api;

    @BeforeEach
    void holders() {
        sender = newHolder("Joana Reis", 10_000);
        recipient = newHolder("Kleber Melo", 0);
        api = as(sender);
    }

    @AfterEach
    void ledgerBack() {
        LEDGER_DOWN.set(false);
    }

    @Test
    void retryWithTheSameKeyCompletesThePendingTransfer() {
        String key = key();
        LEDGER_DOWN.set(true);

        var down = api.transfer(key, recipient.email(), 4_000);

        assertThat(down.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(down.getHeaders().getFirst("Retry-After")).isEqualTo("2");
        assertThat(problemType(down)).isEqualTo(problem("ledger-unavailable"));
        assertThat(statuses()).isEqualTo("PENDING");
        assertThat(ledgerBalance(sender.ledgerAccountId())).isEqualTo(10_000);

        LEDGER_DOWN.set(false);
        var retry = api.transfer(key, recipient.email(), 4_000);

        assertThat(retry.getStatusCode().is2xxSuccessful()).isTrue();
        assertThat(retry.getBody().get("status").asText()).isEqualTo("COMPLETED");
        assertThat(statuses()).isEqualTo("COMPLETED");
        assertThat(ledgerBalance(sender.ledgerAccountId())).isEqualTo(6_000);
        assertThat(senderPostings()).isEqualTo(2);
    }

    @Test
    void resumerCompletesAPendingTransferNobodyRetried() {
        String key = key();
        LEDGER_DOWN.set(true);
        assertThat(api.transfer(key, recipient.email(), 2_500).getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        clock.advance(Duration.ofSeconds(11));
        assertThat(resumer.resume()).isZero();
        assertThat(statuses()).isEqualTo("PENDING");

        LEDGER_DOWN.set(false);
        assertThat(resumer.resume()).isGreaterThanOrEqualTo(1);

        assertThat(statuses()).isEqualTo("COMPLETED");
        assertThat(ledgerBalance(sender.ledgerAccountId())).isEqualTo(7_500);
        assertThat(ledgerBalance(recipient.ledgerAccountId())).isEqualTo(2_500);
        var replay = api.transfer(key, recipient.email(), 2_500);
        assertThat(replay.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(replay.getHeaders().getFirst("Idempotent-Replayed")).isEqualTo("true");
        assertThat(replay.getBody().get("status").asText()).isEqualTo("COMPLETED");
        assertThat(ledgerBalance(sender.ledgerAccountId())).isEqualTo(7_500);
    }

    @Test
    void resumerLeavesRecentTransfersToTheClient() {
        LEDGER_DOWN.set(true);
        api.transfer(key(), recipient.email(), 1_000);
        LEDGER_DOWN.set(false);

        resumer.resume();

        assertThat(statuses()).isEqualTo("PENDING");
    }

    @Test
    void pendingTransferIsVisibleAsPending() {
        LEDGER_DOWN.set(true);
        api.transfer(key(), recipient.email(), 1_000);
        UUID id = jdbc.sql("SELECT id FROM pix_transfer WHERE holder_id = :h").param("h", sender.id()).query(UUID.class).single();

        var fetched = api.get("/pix/transfers/" + id);

        assertThat(fetched.getBody().get("status").asText()).isEqualTo("PENDING");
        assertThat(fetched.getBody().get("completedAt").isNull()).isTrue();
    }

    private String statuses() {
        return jdbc.sql("SELECT string_agg(status, ',') FROM pix_transfer WHERE holder_id = :h").param("h", sender.id())
                .query(String.class).single();
    }

    /** Postings on the sender's wallet: the opening deposit plus one per transfer that reached the ledger. */
    private long senderPostings() {
        return new org.springframework.boot.test.web.client.TestRestTemplate()
                .getForObject(ledgerUrl() + "/accounts/" + sender.ledgerAccountId() + "/postings",
                        com.fasterxml.jackson.databind.JsonNode.class)
                .get("items").size();
    }
}
