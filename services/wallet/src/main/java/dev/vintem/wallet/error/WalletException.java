package dev.vintem.wallet.error;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;

/** A business rule violation, rendered as RFC 7807 problem+json by {@link ProblemHandler}. */
public class WalletException extends RuntimeException {

    private final String slug;
    private final HttpStatus status;
    /** Seconds for a {@code Retry-After} header, or null. */
    private final Long retryAfterSeconds;
    /** Extension members of the problem document, for clients to build their own message. */
    private final Map<String, Object> properties;

    private WalletException(String slug, HttpStatus status, String detail) {
        this(slug, status, detail, null, Map.of());
    }

    private WalletException(String slug, HttpStatus status, String detail, Long retryAfterSeconds, Map<String, Object> properties) {
        super(detail);
        this.slug = slug;
        this.status = status;
        this.retryAfterSeconds = retryAfterSeconds;
        this.properties = properties;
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

    public Map<String, Object> properties() {
        return properties;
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
        return tooManyAttempts("too many failed sign-ins", wait);
    }

    /** Same slug as the per-CPF lockout, so clients show one message for both; the detail says which limit. */
    public static WalletException tooManyAttemptsFromAddress(Duration wait) {
        return tooManyAttempts("too many sign-in attempts from this address", wait);
    }

    private static WalletException tooManyAttempts(String reason, Duration wait) {
        long seconds = Math.max(1, (wait.toMillis() + 999) / 1000);
        return new WalletException("too-many-attempts", HttpStatus.TOO_MANY_REQUESTS,
                reason + "; try again in " + Math.max(1, (seconds + 59) / 60) + " minutes", seconds, Map.of());
    }

    public static WalletException invalidIdempotencyKey(int maxLength) {
        return new WalletException("validation", HttpStatus.BAD_REQUEST,
                "Idempotency-Key must be 1 to " + maxLength + " non-blank characters");
    }

    public static WalletException pixKeyNotFound(String key) {
        return new WalletException("pix-key-not-found", HttpStatus.NOT_FOUND, "no Vintém account holds the Pix key " + key);
    }

    public static WalletException selfTransfer() {
        return new WalletException("self-transfer", HttpStatus.UNPROCESSABLE_ENTITY, "the Pix key belongs to your own account");
    }

    public static WalletException limitExceeded(long maxMinor) {
        return new WalletException("limit-exceeded", HttpStatus.UNPROCESSABLE_ENTITY,
                "a single Pix transfer can move at most " + maxMinor + " minor units", null, Map.of("maxAmountMinor", maxMinor));
    }

    public static WalletException insufficientBalance() {
        return new WalletException("insufficient-balance", HttpStatus.UNPROCESSABLE_ENTITY,
                "the wallet balance does not cover this transfer");
    }

    /** The ledger refused the entry for a reason no retry fixes; the transfer is FAILED and no money moved. */
    public static WalletException transferRejected() {
        return new WalletException("transfer-rejected", HttpStatus.UNPROCESSABLE_ENTITY,
                "the ledger refused this transfer; no money moved");
    }

    public static WalletException idempotencyConflict(String key) {
        return new WalletException("idempotency-conflict", HttpStatus.CONFLICT,
                "idempotency key " + key + " was already used with a different request");
    }

    public static WalletException transferNotFound(UUID id) {
        return new WalletException("transfer-not-found", HttpStatus.NOT_FOUND, "transfer " + id + " does not exist");
    }

    public static WalletException chargeNotFound() {
        return new WalletException("charge-not-found", HttpStatus.NOT_FOUND, "no Vintém merchant has a Pix charge with this code");
    }

    public static WalletException chargeExpired() {
        return new WalletException("charge-expired", HttpStatus.UNPROCESSABLE_ENTITY,
                "this Pix charge has expired; ask the merchant for a new code");
    }

    public static WalletException chargeAlreadyPaid() {
        return new WalletException("charge-already-paid", HttpStatus.CONFLICT, "this Pix charge is already paid");
    }

    public static WalletException chargePaymentInProgress() {
        return new WalletException("charge-payment-in-progress", HttpStatus.CONFLICT,
                "this Pix charge is being paid right now; check it again in a moment");
    }

    /** The charge was cancelled, refunded or otherwise can no longer be paid. */
    public static WalletException chargeNotPayable() {
        return new WalletException("charge-not-payable", HttpStatus.CONFLICT, "this Pix charge can no longer be paid");
    }

    public static WalletException insufficientBalanceForCharge() {
        return new WalletException("insufficient-balance", HttpStatus.UNPROCESSABLE_ENTITY,
                "the wallet balance does not cover this charge");
    }

    /** Payments refused the call for a reason no retry fixes; the payment is FAILED and no money moved. */
    public static WalletException chargePaymentRejected() {
        return new WalletException("charge-payment-rejected", HttpStatus.UNPROCESSABLE_ENTITY,
                "payments refused this payment; no money moved");
    }

    public static WalletException chargePaymentNotFound(UUID id) {
        return new WalletException("charge-payment-not-found", HttpStatus.NOT_FOUND, "charge payment " + id + " does not exist");
    }

    public static WalletException invalidPixCode(String reason) {
        return new WalletException("invalid-pix-code", HttpStatus.UNPROCESSABLE_ENTITY, "not a valid Pix copy-and-paste code: " + reason);
    }
}
