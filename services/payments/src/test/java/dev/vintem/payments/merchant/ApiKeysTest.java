package dev.vintem.payments.merchant;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ApiKeysTest {

    @Test
    void generatedKeysHaveTheSandboxFormatAndAreUnique() {
        String first = ApiKeys.generate();
        String second = ApiKeys.generate();

        assertThat(first).matches("vk_test_[A-Za-z0-9]{32}");
        assertThat(first).isNotEqualTo(second);
        assertThat(ApiKeys.looksValid(first)).isTrue();
        assertThat(ApiKeys.looksValid("vk_test_short")).isFalse();
        assertThat(ApiKeys.looksValid(null)).isFalse();
    }

    @Test
    void hashIsAStableSha256Hex() {
        String key = "vk_test_SamplePadariaCentralSandbox00001";

        assertThat(ApiKeys.hash(key)).matches("[0-9a-f]{64}").isEqualTo(ApiKeys.hash(key));
        assertThat(ApiKeys.hash(key)).isNotEqualTo(ApiKeys.hash(ApiKeys.generate()));
    }
}
