package dev.vintem.payments.risk;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class CardFingerprintTest {

    final CardFingerprint fingerprint = new CardFingerprint("sandbox-test-key");

    @Test
    void sameCardSameFingerprintDifferentCardDifferentFingerprint() {
        String pan = "4111111111111111";

        assertThat(fingerprint.of(pan)).isEqualTo(fingerprint.of(pan)).matches("[0-9a-f]{64}").doesNotContain(pan);
        assertThat(fingerprint.of("4000000000000051")).isNotEqualTo(fingerprint.of(pan));
    }

    @Test
    void theKeyChangesTheFingerprint() {
        assertThat(new CardFingerprint("another-key").of("4111111111111111")).isNotEqualTo(fingerprint.of("4111111111111111"));
    }
}
