package dev.vintem.payments.user;

import dev.vintem.payments.error.PaymentException;
import dev.vintem.payments.merchant.Merchant;
import dev.vintem.payments.merchant.MerchantRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Dashboard sign-in with e-mail address and password, as the wallet does with CPF (ADR 0011): consecutive
 * failures lock the address typed whether or not a user has it, and every attempt costs one BCrypt check, so
 * an unknown address and a wrong password look the same.
 */
@Service
public class SessionService {

    public record Created(String token, Instant expiresAt, MerchantUser user, Merchant merchant) {}

    private sealed interface Outcome {
        record SignedIn(Created created) implements Outcome {}

        record Failed() implements Outcome {}

        record Locked(Duration remaining) implements Outcome {}
    }

    private final UserRepository users;
    private final UserSessionRepository sessions;
    private final UserSignInThrottleRepository throttle;
    private final MerchantRepository merchants;
    private final BCryptPasswordEncoder passwords;
    private final UserProperties properties;
    private final TransactionTemplate tx;
    private final Clock clock;
    /** Compared against when the address is unknown or locked, so every attempt costs one BCrypt check. */
    private final String dummyHash;

    public SessionService(UserRepository users, UserSessionRepository sessions, UserSignInThrottleRepository throttle,
            MerchantRepository merchants, BCryptPasswordEncoder passwords, UserProperties properties,
            TransactionTemplate tx, Clock clock) {
        this.users = users;
        this.sessions = sessions;
        this.throttle = throttle;
        this.merchants = merchants;
        this.passwords = passwords;
        this.properties = properties;
        this.tx = tx;
        this.clock = clock;
        this.dummyHash = passwords.encode("no user has this password");
    }

    public Created signIn(String email, String password) {
        String normalized = UserTokens.normalizeEmail(email);
        // The failure counter must be committed, so the outcome is decided inside the transaction and thrown after it.
        Outcome outcome = tx.execute(status -> attempt(normalized, password));
        return switch (outcome) {
            case Outcome.SignedIn signedIn -> signedIn.created();
            case Outcome.Failed ignored -> throw PaymentException.invalidCredentials();
            case Outcome.Locked locked -> {
                passwords.matches(password, dummyHash);
                throw PaymentException.tooManyAttempts(locked.remaining());
            }
        };
    }

    /** Starts a session for {@code user} in the caller's transaction (sign-in and accepting an invite). */
    Created start(MerchantUser user) {
        Instant now = clock.instant();
        String token = UserTokens.session();
        Instant expiresAt = now.plus(properties.sessionTtl());
        sessions.insert(UUID.randomUUID(), user.id(), UserTokens.hash(token), expiresAt, now);
        Merchant merchant = merchants.findById(user.merchantId()).orElseThrow();
        return new Created(token, expiresAt, user, merchant);
    }

    public void signOut(UUID sessionId) {
        sessions.delete(sessionId);
    }

    /** The live session a bearer token belongs to; empty for unknown, expired or malformed tokens. */
    public Optional<UserSessionRepository.Active> resolve(String token) {
        if (!UserTokens.looksLikeSession(token)) {
            return Optional.empty();
        }
        return sessions.findActive(UserTokens.hash(token), clock.instant());
    }

    private Outcome attempt(String email, String password) {
        String emailHash = UserTokens.hash(email);
        Instant now = clock.instant();
        Instant lockedUntil = throttle.lockedUntil(emailHash).orElse(null);
        if (lockedUntil != null && lockedUntil.isAfter(now)) {
            return new Outcome.Locked(Duration.between(now, lockedUntil));
        }
        var credentials = users.credentialsByEmail(email).orElse(null);
        boolean matches = passwords.matches(password, credentials == null ? dummyHash : credentials.passwordHash());
        if (credentials == null || !matches) {
            throttle.recordFailure(emailHash, properties.maxFailedSignIns(), now.plus(properties.lockout()), now);
            return new Outcome.Failed();
        }
        throttle.reset(emailHash);
        return new Outcome.SignedIn(start(credentials.user()));
    }
}
