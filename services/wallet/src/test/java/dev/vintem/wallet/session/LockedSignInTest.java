package dev.vintem.wallet.session;

import static org.assertj.core.api.Assertions.assertThat;

import dev.vintem.wallet.WalletTestBase;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * A locked-out document still pays one BCrypt check per attempt, but not while holding its throttle
 * row and a database connection: a burst of 429s on one CPF must not queue up behind each other's
 * BCrypt and starve the pool for everyone else.
 */
@Import(LockedSignInTest.RecordingEncoder.class)
class LockedSignInTest extends WalletTestBase {

    /** Remembers, for each password check, whether a transaction was open at the time. */
    @TestConfiguration
    static class RecordingEncoder {
        @Bean
        @Primary
        RecordingPasswordEncoder recordingPasswordEncoder() {
            return new RecordingPasswordEncoder();
        }
    }

    static class RecordingPasswordEncoder extends BCryptPasswordEncoder {
        final List<Boolean> checksInTransaction = new CopyOnWriteArrayList<>();

        @Override
        public boolean matches(CharSequence rawPassword, String encodedPassword) {
            checksInTransaction.add(TransactionSynchronizationManager.isActualTransactionActive());
            return super.matches(rawPassword, encodedPassword);
        }
    }

    @Autowired
    RecordingPasswordEncoder passwords;

    @Test
    void aLockedAttemptChecksThePasswordOutsideTheTransaction() {
        TestHolder holder = newHolder("Locked Check Holder", 0);
        for (int i = 0; i < 5; i++) {
            api().signIn(holder.document(), "wrong");
        }
        passwords.checksInTransaction.clear();

        assertThat(api().signIn(holder.document(), PASSWORD).getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);

        assertThat(passwords.checksInTransaction).containsExactly(false);
    }
}
