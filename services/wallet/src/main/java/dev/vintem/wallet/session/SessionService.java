package dev.vintem.wallet.session;

import dev.vintem.wallet.error.WalletException;
import dev.vintem.wallet.holder.Holder;
import dev.vintem.wallet.holder.HolderRepository;
import dev.vintem.wallet.holder.HolderRepository.Credentials;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Sandbox sign-in with CPF and password. Consecutive failures lock the CPF for a while, counted per
 * CPF typed whether or not a holder has it, so an unknown CPF and a wrong password get the same
 * answer, the same lockout and the same BCrypt cost. Attempts are also capped per client address
 * ({@link AddressThrottle}), which catches one password tried across many CPFs.
 */
@Service
public class SessionService {

    public record Created(String token, Instant expiresAt, Holder holder) {}


    private sealed interface Outcome {
        record SignedIn(Created created) implements Outcome {}

        record Failed() implements Outcome {}

        record Locked(Duration remaining) implements Outcome {}
    }

    private final HolderRepository holders;
    private final SessionRepository sessions;
    private final SignInThrottleRepository throttle;
    private final AddressThrottle addressThrottle;
    private final BCryptPasswordEncoder passwords;
    private final SessionProperties properties;
    private final TransactionTemplate tx;
    private final Clock clock;
    /** Compared against when the CPF is unknown or locked, so every attempt costs one BCrypt check. */
    private final String dummyHash;

    public SessionService(HolderRepository holders, SessionRepository sessions, SignInThrottleRepository throttle,
            AddressThrottle addressThrottle, BCryptPasswordEncoder passwords, SessionProperties properties,
            TransactionTemplate tx, Clock clock) {
        this.holders = holders;
        this.sessions = sessions;
        this.throttle = throttle;
        this.addressThrottle = addressThrottle;
        this.passwords = passwords;
        this.properties = properties;
        this.tx = tx;
        this.clock = clock;
        this.dummyHash = passwords.encode("no holder has this password");
    }

    /**
     * @param clientAddress the caller's IP; its budget is taken before any database or BCrypt work, so a refused
     *                      attempt costs one Redis call
     */
    public Created signIn(String document, String password, String clientAddress) {
        addressThrottle.check(clientAddress);
        String digits = document.replaceAll("[.\\-\\s]", "");
        // The failure counter must be committed, so the outcome is decided inside the transaction and thrown after it.
        Outcome outcome = tx.execute(status -> attempt(digits, password));
        return switch (outcome) {
            case Outcome.SignedIn signedIn -> signedIn.created();
            case Outcome.Failed ignored -> throw WalletException.invalidCredentials();
            case Outcome.Locked locked -> {
                // Same BCrypt cost as any other answer, paid after the transaction so a burst of locked
                // attempts does not hold the document's row and a connection through each check.
                passwords.matches(password, dummyHash);
                throw WalletException.tooManyAttempts(locked.remaining());
            }
        };
    }

    public void signOut(UUID sessionId) {
        sessions.delete(sessionId);
    }

    private Outcome attempt(String document, String password) {
        String documentHash = SessionTokens.hash(document);
        Instant now = clock.instant();
        Instant lockedUntil = throttle.lockedUntil(documentHash).orElse(null);
        if (lockedUntil != null && lockedUntil.isAfter(now)) {
            return new Outcome.Locked(Duration.between(now, lockedUntil));
        }
        Credentials credentials = holders.credentialsByDocument(document).orElse(null);
        boolean matches = passwords.matches(password, credentials == null ? dummyHash : credentials.passwordHash());
        if (credentials == null || !matches) {
            throttle.recordFailure(documentHash, properties.maxFailedSignIns(), now.plus(properties.lockout()), now);
            return new Outcome.Failed();
        }
        throttle.reset(documentHash);
        UUID holderId = credentials.holder().id();
        String token = SessionTokens.generate();
        Instant expiresAt = now.plus(properties.sessionTtl());
        sessions.insert(UUID.randomUUID(), holderId, SessionTokens.hash(token), expiresAt, now);
        return new Outcome.SignedIn(new Created(token, expiresAt, credentials.holder()));
    }
}
