package dev.vintem.payments.webhook;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.Test;

class WebhookBackoffTest {

    final WebhookBackoff backoff = new WebhookBackoff(Duration.ofSeconds(15), Duration.ofHours(1));

    @Test
    void doublesFromFifteenSecondsUpToOneHour() {
        assertThat(backoff.delayAfter(1, 1.0)).isEqualTo(Duration.ofSeconds(15));
        assertThat(backoff.delayAfter(2, 1.0)).isEqualTo(Duration.ofSeconds(30));
        assertThat(backoff.delayAfter(3, 1.0)).isEqualTo(Duration.ofSeconds(60));
        assertThat(backoff.delayAfter(8, 1.0)).isEqualTo(Duration.ofSeconds(15 * 128));
        assertThat(backoff.delayAfter(9, 1.0)).isEqualTo(Duration.ofHours(1));
        assertThat(backoff.delayAfter(64, 1.0)).isEqualTo(Duration.ofHours(1));
    }

    @Test
    void jitterScalesTheDelay() {
        assertThat(backoff.delayAfter(1, 0.8)).isEqualTo(Duration.ofSeconds(12));
        assertThat(backoff.delayAfter(1, 1.2)).isEqualTo(Duration.ofSeconds(18));
        assertThat(backoff.delayAfter(20, 1.2)).isEqualTo(Duration.ofMinutes(72));
    }
}
