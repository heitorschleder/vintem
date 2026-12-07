package dev.vintem.payments.pix;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.vintem.payments.error.PaymentException;
import org.junit.jupiter.api.Test;

/**
 * With no token configured the wallet rail does not exist, as the admin API. A unit test: one more
 * Spring context with its own properties would hold another pool of connections to the shared Postgres.
 */
class WalletRailDisabledTest {

    @Test
    void railIs404WithoutAToken() {
        var controller = new WalletRailController(null, new WalletRailProperties(""));

        assertThatThrownBy(() -> controller.charge("", "ANY"))
                .isInstanceOfSatisfying(PaymentException.class, e -> org.assertj.core.api.Assertions.assertThat(e.slug()).isEqualTo("not-found"));
        assertThatThrownBy(() -> controller.charge("anything", "ANY"))
                .isInstanceOfSatisfying(PaymentException.class, e -> org.assertj.core.api.Assertions.assertThat(e.slug()).isEqualTo("not-found"));
    }
}
