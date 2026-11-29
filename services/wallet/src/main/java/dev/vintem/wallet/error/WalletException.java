package dev.vintem.wallet.error;

import java.time.Duration;
import java.util.UUID;
import org.springframework.http.HttpStatus;

/** A business rule violation, rendered as RFC 7807 problem+json by {@link ProblemHandler}. */
public class WalletException extends RuntimeException {

    private final String slug;
    private final HttpStatus status;
    /** Seconds for a {@code Retry-After} header, or null. */
    private final Long retryAfterSeconds;

    private WalletException(String slug, HttpStatus status, String detail) {
        this(slug, status, detail, null);
    }

    private WalletException(String slug, HttpStatus status, String detail, Long retryAfterSeconds) {
        super(detail);
        this.slug = slug;
        this.status = status;
        this.retryAfterSeconds = retryAfterSeconds;
    }

    public String slug() {
        return slug;
    }

    public HttpStatus status() {
        return status;
    }

    public Long retryAfterSeconds() {
        return retryAfterSeconds;
    }

    public static WalletException validation(String detail) {
        return new WalletException("validation", HttpStatus.UNPROCESSABLE_ENTITY, detail);
    }

    public static WalletException unauthenticated(String detail) {
        return new WalletException("unauthenticated", HttpStatus.UNAUTHORIZED, detail);
    }

    /** Same answer for an unknown CPF and a wrong password, so the API does not reveal who has an account. */
    public static WalletException invalidCredentials() {
        return new WalletException("invalid-credentials", HttpStatus.UNAUTHORIZED, "CPF or password is incorrect");
    }

    public static WalletException tooManyAttempts(Duration wait) {
        long seconds = Math.max(1, (wait.toMillis() + 999) / 1000);
        return new WalletException("too-many-attempts", HttpStatus.TOO_MANY_REQUESTS,
                "too many failed sign-ins; try again in " + Math.max(1, (seconds + 59) / 60) + " minutes", seconds);
    }
}
