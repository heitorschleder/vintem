package dev.vintem.payments.ledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.vintem.payments.PaymentsTestBase;
import dev.vintem.payments.error.PaymentException;
import dev.vintem.payments.ledger.LedgerClient.LedgerPosting;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.client.RestClient;

class LedgerClientTest extends PaymentsTestBase {

    @Autowired
    LedgerClient ledger;

    @Autowired
    LedgerProperties properties;

    @Autowired
    RestClient.Builder builder;

    @Test
    void readsAccounts() {
        UUID merchant = UUID.fromString(MERCHANT);
        assertThat(ledger.account(merchant)).contains(new LedgerClient.LedgerAccount(merchant, "LIABILITY", "BRL"));
        assertThat(ledger.account(UUID.randomUUID())).isEmpty();
    }

    @Test
    void sameKeyMovesMoneyOnce() {
        UUID merchant = UUID.fromString(MERCHANT);
        long before = LedgerBalances.of(merchant);
        String key = "test:" + UUID.randomUUID();
        var postings = List.of(
                new LedgerPosting(properties.cardClearingAccount(), "DEBIT", 250, "BRL"),
                new LedgerPosting(merchant, "CREDIT", 250, "BRL"));

        ledger.post(key, "client test", postings);
        ledger.post(key, "client test", postings);

        assertThat(LedgerBalances.of(merchant)).isEqualTo(before + 250);
    }

    @Test
    void insufficientBalanceBecomesABusinessError() {
        UUID emptyWallet = UUID.fromString("00000000-0000-4000-8000-000000000004");
        var postings = List.of(
                new LedgerPosting(emptyWallet, "DEBIT", 1, "BRL"),
                new LedgerPosting(properties.cardClearingAccount(), "CREDIT", 1, "BRL"));

        assertThatThrownBy(() -> ledger.post("test:" + UUID.randomUUID(), "overdraft", postings))
                .isInstanceOfSatisfying(PaymentException.class, e -> assertThat(e.slug()).isEqualTo("insufficient-balance"));
    }

    @Test
    void unreachableLedgerIsReportedAsUnavailable() {
        var offline = new LedgerClient(builder, new LedgerProperties("http://localhost:1", null, null));

        assertThatThrownBy(() -> offline.account(UUID.randomUUID())).isInstanceOf(LedgerUnavailableException.class);
    }
}
