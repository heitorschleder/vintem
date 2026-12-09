package dev.vintem.payments.user;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class UserTokensTest {

    @Test
    void tokensCarryTheirPrefixAndDiffer() {
        String session = UserTokens.session();
        String invite = UserTokens.invite();

        assertThat(session).startsWith("vs_").hasSize(46);
        assertThat(invite).startsWith("vi_").hasSize(46);
        assertThat(UserTokens.session()).isNotEqualTo(session);
        assertThat(UserTokens.looksLikeSession(session)).isTrue();
        assertThat(UserTokens.looksLikeSession(invite)).isFalse();
        assertThat(UserTokens.looksLikeInvite(invite)).isTrue();
        assertThat(UserTokens.looksLikeInvite(session)).isFalse();
        assertThat(UserTokens.looksLikeSession("vs_short")).isFalse();
    }

    @Test
    void hashIsHexSha256() {
        assertThat(UserTokens.hash("abc"))
                .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
    }

    @Test
    void emailsAreNormalized() {
        assertThat(UserTokens.normalizeEmail(" Ana@Example.COM ")).isEqualTo("ana@example.com");
    }
}
