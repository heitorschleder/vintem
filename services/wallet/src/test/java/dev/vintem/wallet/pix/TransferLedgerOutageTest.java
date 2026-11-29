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
    static final AtomicBoolean RESPONSE_LOST = new AtomicBoolean();

    /**
     * Fails every ledger journal-entry post at the connection level while {@link #LEDGER_DOWN} is set.
     * While {@link #RESPONSE_LOST} is set the post reaches the ledger, and its response is lost.
     */
    @TestConfiguration
    static class Outage {
        @Bean
        RestClientCustomizer ledgerOutage() {
            return builder -> builder.requestInterceptor((request, body, execution) -> {
                boolean post = request.getURI().getPath().equals("/journal-entries");
                if (LEDGER_DOWN.get() && post) {
                    throw new IOException("ledger down (test)");
                }
                var response = execution.execute(request, body);
                if (RESPONSE_LOST.get() && post) {
                    response.close();
                    throw new IOException("response lost (test)");
                }
                return response;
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
        RESPONSE_LOST.set(false);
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
    void retryAfterALostResponseCompletesWithOneLedgerEntry() {
        String key = key();
        RESPONSE_LOST.set(true);

        var lost = api.transfer(key, recipient.email(), 3_000);

        assertThat(lost.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(statuses()).isEqualTo("PENDING");
        assertThat(ledgerBalance(sender.ledgerAccountId())).isEqualTo(7_000);

        RESPONSE_LOST.set(false);
        var retry = api.transfer(key, recipient.email(), 3_000);

        assertThat(retry.getStatusCode().is2xxSuccessful()).isTrue();
        assertThat(retry.getBody().get("status").asText()).isEqualTo("COMPLETED");
        assertThat(statuses()).isEqualTo("COMPLETED");
        assertThat(ledgerBalance(sender.ledgerAccountId())).isEqualTo(7_000);
        assertThat(ledgerBalance(recipient.ledgerAccountId())).isEqualTo(3_000);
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

    @Test
    void listsTheSendersOwnPendingTransfersNewestFirst() {
        api.transfer(key(), recipient.email(), 1_000);
        LEDGER_DOWN.set(true);
        api.transfer(key(), recipient.email(), 1_100);
        clock.advance(Duration.ofSeconds(1));
        api.transfer(key(), recipient.email(), 1_200);
        TestHolder other = newHolder("Outra Pessoa", 5_000);
        as(other).transfer(key(), recipient.email(), 900);

        var response = api.get("/pix/transfers?status=PENDING");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        var items = response.getBody().get("items");
        assertThat(items).hasSize(2);
        assertThat(items.get(0).get("amountMinor").asLong()).isEqualTo(1_200);
        assertThat(items.get(1).get("amountMinor").asLong()).isEqualTo(1_100);
        assertThat(items.get(0).get("status").asText()).isEqualTo("PENDING");
        assertThat(items.get(0).at("/recipient/name").asText()).isEqualTo("Kleber Melo");
    }

    @Test
    void pendingListIsCappedAtTen() {
        LEDGER_DOWN.set(true);
        for (int i = 0; i < 11; i++) {
            api.transfer(key(), recipient.email(), 100 + i);
        }

        assertThat(api.get("/pix/transfers?status=PENDING").getBody().get("items")).hasSize(10);
    }

    @Test
    void listingNeedsAKnownStatus() {
        var response = api.get("/pix/transfers?status=LOST");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(problemType(response)).isEqualTo(problem("validation"));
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
