package dev.vintem.payments.link;

import static dev.vintem.payments.PaymentsApi.problem;
import static dev.vintem.payments.PaymentsApi.problemType;
import static dev.vintem.payments.link.LinkTestSupport.createLink;
import static dev.vintem.payments.link.LinkTestSupport.key;
import static dev.vintem.payments.link.LinkTestSupport.status;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.vintem.payments.MutableClock;
import dev.vintem.payments.PaymentsApi;
import dev.vintem.payments.PaymentsTestBase;
import dev.vintem.payments.TestMerchants;
import dev.vintem.payments.TestMerchants.TestMerchant;
import dev.vintem.payments.card.SandboxCards;
import dev.vintem.payments.ledger.LedgerBalances;
import dev.vintem.payments.pix.WalletRail;
import dev.vintem.pix.BrCode;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;

class PublicPaymentLinkApiTest extends PaymentsTestBase {

    @Autowired
    TestRestTemplate http;

    @Autowired
    MutableClock clock;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    ObjectMapper json;

    TestMerchant merchant;
    PaymentsApi api;
    LinkTestSupport buyer;

    @BeforeEach
    void setUp() {
        merchant = TestMerchants.create(http);
        api = new PaymentsApi(http, merchant.apiKey());
        buyer = new LinkTestSupport(http);
    }

    @AfterEach
    void resetClock() {
        clock.reset();
    }

    @Test
    void publicViewHidesInternals() {
        String id = createLink(api, 4_990, null);

        var response = buyer.view(id);

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        JsonNode view = response.getBody();
        assertThat(view.get("merchantName").asText()).isEqualTo("Test merchant");
        assertThat(view.get("amountMinor").asLong()).isEqualTo(4_990);
        assertThat(view.get("description").asText()).isEqualTo("Cesta de Natal");
        assertThat(status(response)).isEqualTo("OPEN");
        assertThat(view.get("pix").isNull()).isTrue();
        assertThat(view.has("merchantId")).isFalse();
        assertThat(view.has("paymentId")).isFalse();
        assertThat(view.has("url")).isFalse();
        assertThat(response.toString()).doesNotContain(merchant.id().toString());
    }

    @Test
    void unknownLink() {
        var response = buyer.view(UUID.randomUUID().toString());
        assertThat(response.getStatusCode().value()).isEqualTo(404);
        assertThat(problemType(response)).isEqualTo(problem("payment-link-not-found"));
    }

    @Test
    void pixChargeIsReused() {
        String id = createLink(api, 4_990, null);

        String first = buyer.pix(id).getBody().get("pix").get("copyPaste").asText();
        String second = buyer.pix(id).getBody().get("pix").get("copyPaste").asText();

        assertThat(second).isEqualTo(first);
        assertThat(BrCode.parse(first).amountMinor()).isEqualTo(4_990);
        assertThat(buyer.view(id).getBody().get("pix").get("copyPaste").asText()).isEqualTo(first);
        assertThat(api.get("/payments?limit=10").getBody().get("data")).hasSize(1);
    }

    @Test
    void anExpiredPixChargeIsReplacedByANewOne() {
        String id = createLink(api, 4_990, null);
        String first = buyer.pix(id).getBody().get("pix").get("copyPaste").asText();
        clock.advance(Duration.ofMinutes(31));

        assertThat(buyer.view(id).getBody().get("pix").isNull()).isTrue();
        assertThat(buyer.pix(id).getBody().get("pix").get("copyPaste").asText()).isNotEqualTo(first);
    }

    @Test
    void pixChargeNeverOutlivesLink() {
        Instant linkExpiry = clock.instant().plus(Duration.ofMinutes(10));
        String id = createLink(api, 4_990, linkExpiry);

        Instant pixExpiry = Instant.parse(buyer.pix(id).getBody().get("pix").get("expiresAt").asText());

        assertThat(pixExpiry).isEqualTo(linkExpiry);
    }

    @Test
    void sandboxBankPayingThePixPaysTheLink() {
        String id = createLink(api, 4_990, null);
        long before = LedgerBalances.of(merchant.ledgerAccountId());

        assertThat(buyer.sandboxBankPays(buyer.pixTxid(id)).getStatusCode().value()).isEqualTo(200);

        var view = buyer.view(id);
        assertThat(status(view)).isEqualTo("PAID");
        assertThat(view.getBody().get("paidAt").isNull()).isFalse();
        assertThat(view.getBody().get("pix").isNull()).isTrue();
        JsonNode link = api.get("/payment-links/" + id).getBody();
        assertThat(link.get("status").asText()).isEqualTo("PAID");
        assertThat(api.get("/payments/" + link.get("paymentId").asText()).getBody().get("status").asText()).isEqualTo("PAID");
        assertThat(LedgerBalances.of(merchant.ledgerAccountId())).isEqualTo(before + 4_990);

        var again = buyer.pix(id);
        assertThat(again.getStatusCode().value()).isEqualTo(409);
        assertThat(problemType(again)).isEqualTo(problem("payment-link-paid"));
        var card = buyer.card(id, key(), SandboxCards.fresh(SandboxCards.APPROVED));
        assertThat(card.getStatusCode().value()).isEqualTo(409);
        assertThat(problemType(card)).isEqualTo(problem("payment-link-paid"));
    }

    @Test
    void walletPayingThePixPaysTheLink() {
        String id = createLink(api, 4_990, null);
        UUID wallet = WalletRail.fundedWallet(10_000);

        var paid = new WalletRail(http).pay(buyer.pixTxid(id), wallet, "ref-" + UUID.randomUUID());

        assertThat(paid.getStatusCode().value()).isEqualTo(200);
        assertThat(status(buyer.view(id))).isEqualTo("PAID");
        assertThat(LedgerBalances.of(wallet)).isEqualTo(10_000 - 4_990);
    }

    @Test
    void cardPaysTheLink() {
        String id = createLink(api, 4_990, null);
        long before = LedgerBalances.of(merchant.ledgerAccountId());

        var response = buyer.card(id, key(), SandboxCards.fresh(SandboxCards.APPROVED));

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody().get("payment").get("status").asText()).isEqualTo("CAPTURED");
        assertThat(response.getBody().get("payment").get("last4").asText()).isEqualTo("1111");
        assertThat(response.getBody().get("link").get("status").asText()).isEqualTo("PAID");
        assertThat(LedgerBalances.of(merchant.ledgerAccountId())).isEqualTo(before + 4_990);
    }

    @Test
    void declinedCardLeavesLinkOpen() {
        String id = createLink(api, 4_990, null);

        var declined = buyer.card(id, key(), SandboxCards.fresh(SandboxCards.INSUFFICIENT_FUNDS));

        assertThat(declined.getStatusCode().value()).isEqualTo(200);
        assertThat(declined.getBody().get("payment").get("status").asText()).isEqualTo("DECLINED");
        assertThat(declined.getBody().get("payment").get("declineReason").asText()).isEqualTo("insufficient_funds");
        assertThat(declined.getBody().get("link").get("status").asText()).isEqualTo("OPEN");

        var approved = buyer.card(id, key(), SandboxCards.fresh(SandboxCards.APPROVED));
        assertThat(approved.getBody().get("link").get("status").asText()).isEqualTo("PAID");
    }

    @Test
    void sameKeyReplays() {
        String id = createLink(api, 4_990, null);
        long before = LedgerBalances.of(merchant.ledgerAccountId());
        String key = key();
        String card = SandboxCards.fresh(SandboxCards.APPROVED);

        var first = buyer.card(id, key, card);
        var second = buyer.card(id, key, card);

        assertThat(first.getStatusCode().value()).isEqualTo(200);
        assertThat(second.getStatusCode().value()).isEqualTo(200);
        assertThat(second.getBody().get("payment").get("status").asText()).isEqualTo("CAPTURED");
        assertThat(LedgerBalances.of(merchant.ledgerAccountId())).isEqualTo(before + 4_990);
    }

    @Test
    void cardExpiresTheOpenPixCharge() {
        String id = createLink(api, 4_990, null);
        String txid = buyer.pixTxid(id);

        buyer.card(id, key(), SandboxCards.fresh(SandboxCards.APPROVED));
        var late = buyer.sandboxBankPays(txid);

        assertThat(late.getStatusCode().value()).isEqualTo(422);
        assertThat(problemType(late)).isEqualTo(problem("pix-charge-expired"));
        var wallet = new WalletRail(http).pay(txid, WalletRail.fundedWallet(10_000), "ref-" + UUID.randomUUID());
        assertThat(problemType(wallet)).isEqualTo(problem("pix-charge-expired"));
    }

    @Test
    void expiredLinkRefusesPayment() {
        String id = createLink(api, 4_990, clock.instant().plus(Duration.ofHours(1)));
        clock.advance(Duration.ofHours(2));

        assertThat(status(buyer.view(id))).isEqualTo("EXPIRED");
        var pix = buyer.pix(id);
        assertThat(pix.getStatusCode().value()).isEqualTo(409);
        assertThat(problemType(pix)).isEqualTo(problem("payment-link-expired"));
        var card = buyer.card(id, key(), SandboxCards.fresh(SandboxCards.APPROVED));
        assertThat(problemType(card)).isEqualTo(problem("payment-link-expired"));
    }

    @Test
    void cardNeedsAnIdempotencyKey() {
        String id = createLink(api, 4_990, null);
        assertThat(buyer.card(id, " ", SandboxCards.APPROVED).getStatusCode().value()).isEqualTo(400);
    }

    @Test
    void publicKeysDoNotTouchTheMerchantsKeys() {
        String id = createLink(api, 4_990, null);
        buyer.card(id, "order-1043", SandboxCards.fresh(SandboxCards.INSUFFICIENT_FUNDS));

        var merchantCall = api.post("/payments/card", "order-1043",
                PaymentsApi.cardRequest(1_000, SandboxCards.fresh(SandboxCards.APPROVED)));

        assertThat(merchantCall.getStatusCode().value()).isEqualTo(201);
    }

    @Test
    void paymentLinkPaidEventIsQueued() throws Exception {
        String id = createLink(api, 4_990, null);

        buyer.card(id, key(), SandboxCards.fresh(SandboxCards.APPROVED));

        String paymentId = api.get("/payment-links/" + id).getBody().get("paymentId").asText();
        List<String> payloads = jdbc.sql("""
                        SELECT payload::text FROM outbox_message
                        WHERE message_key = :payment AND type = 'payment_link.paid'
                        """)
                .param("payment", paymentId)
                .query(String.class)
                .list();
        assertThat(payloads).hasSize(1);
        JsonNode event = json.readTree(payloads.getFirst());
        assertThat(event.get("type").asText()).isEqualTo("payment_link.paid");
        assertThat(event.get("payment").get("id").asText()).isEqualTo(paymentId);
        assertThat(event.get("payment").get("merchantId").asText()).isEqualTo(merchant.id().toString());
        assertThat(event.get("paymentLink").get("id").asText()).isEqualTo(id);
        assertThat(event.get("paymentLink").get("status").asText()).isEqualTo("PAID");
    }
}
