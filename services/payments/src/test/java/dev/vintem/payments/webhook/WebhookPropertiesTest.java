package dev.vintem.payments.webhook;

import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNoException;

import java.time.Duration;
import org.junit.jupiter.api.Test;

class WebhookPropertiesTest {

    @Test
    void theLeaseMustOutlastAWholeBatchOfSlowSends() {
        assertThatNoException().isThrownBy(() -> properties(5, Duration.ofSeconds(5), Duration.ofSeconds(30)));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> properties(20, Duration.ofSeconds(5), Duration.ofSeconds(30)))
                .withMessageContaining("lease");
    }

    private static WebhookProperties properties(int batch, Duration requestTimeout, Duration lease) {
        return new WebhookProperties(8, Duration.ofSeconds(15), Duration.ofHours(1), lease, batch, Duration.ofSeconds(2),
                requestTimeout);
    }
}
