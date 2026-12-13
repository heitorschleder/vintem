package dev.vintem.payments.error;

import java.time.Duration;
import java.util.UUID;
import org.springframework.http.HttpStatus;

/** A business rule violation, rendered as RFC 7807 problem+json by {@link ProblemHandler}. */
public class PaymentException extends RuntimeException {

    /** Detail of every 401 for a missing, malformed, unknown or revoked API key. */
    public static final String API_KEY_REJECTED = "send a valid API key as 'Authorization: Bearer vk_test_...'";

    /** Detail of every 401 for an unknown, expired or signed-out dashboard session. */
    public static final String SESSION_REJECTED = "the dashboard session has ended; sign in again";

    private final String slug;
    private final HttpStatus status;
    private final String challenge;
    private final Long retryAfterSeconds;

    private PaymentException(String slug, HttpStatus status, String detail) {
        this(slug, status, detail, null, null);
    }

    private PaymentException(String slug, HttpStatus status, String detail, String challenge) {
        this(slug, status, detail, challenge, null);
    }

    private PaymentException(String slug, HttpStatus status, String detail, String challenge, Long retryAfterSeconds) {
        super(detail);
        this.slug = slug;
        this.status = status;
        this.challenge = challenge;
        this.retryAfterSeconds = retryAfterSeconds;
    }

    public String slug() {
        return slug;
    }

    public HttpStatus status() {
        return status;
    }

    /** The {@code WWW-Authenticate} challenge to send with this error, or {@code null} for none. */
    public String challenge() {
        return challenge;
    }

    /** Seconds to send in {@code Retry-After}, or {@code null} for none. */
    public Long retryAfterSeconds() {
        return retryAfterSeconds;
    }

    public static PaymentException sampleHistoryUnavailable() {
        return new PaymentException("sample-history-unavailable", HttpStatus.CONFLICT,
                "this merchant already has payments; sample history is written only before the first one, so the "
                        + "statement stays in date order (start from an empty sandbox to get it)");
    }

    public static PaymentException validation(String detail) {
        return new PaymentException("validation", HttpStatus.UNPROCESSABLE_ENTITY, detail);
    }

    public static PaymentException invalidIdempotencyKey(int maxLength) {
        return new PaymentException("validation", HttpStatus.BAD_REQUEST,
                "Idempotency-Key must be 1 to " + maxLength + " non-blank characters");
    }

    public static PaymentException paymentNotFound(String reference) {
        return new PaymentException("payment-not-found", HttpStatus.NOT_FOUND, "payment " + reference + " does not exist");
    }

    public static PaymentException unsupportedCurrency(String currency) {
        return new PaymentException("unsupported-currency", HttpStatus.UNPROCESSABLE_ENTITY,
                "currency " + currency + " is not supported; the sandbox settles BRL only");
    }

    public static PaymentException merchantAccountInvalid(UUID accountId) {
        return new PaymentException("merchant-account-invalid", HttpStatus.UNPROCESSABLE_ENTITY,
                "merchant account " + accountId + " must be an existing BRL LIABILITY account in the ledger");
    }

    public static PaymentException invalidState(UUID paymentId, Object status, String action) {
        return new PaymentException("invalid-state", HttpStatus.CONFLICT,
                "payment " + paymentId + " is " + status + " and cannot be " + action);
    }

    public static PaymentException amountExceedsAvailable(long requested, long available) {
        return new PaymentException("amount-exceeds-available", HttpStatus.UNPROCESSABLE_ENTITY,
                "requested " + requested + " minor units, only " + available + " available");
    }

    public static PaymentException pixChargeExpired(UUID paymentId) {
        return new PaymentException("pix-charge-expired", HttpStatus.UNPROCESSABLE_ENTITY,
                "Pix charge " + paymentId + " has expired");
    }

    public static PaymentException insufficientBalance() {
        return new PaymentException("insufficient-balance", HttpStatus.UNPROCESSABLE_ENTITY,
                "the merchant balance does not cover this refund");
    }

    public static PaymentException payerInsufficientBalance() {
        return new PaymentException("insufficient-balance", HttpStatus.UNPROCESSABLE_ENTITY,
                "the payer's wallet balance does not cover this charge");
    }

    /** The ledger refused the settlement for a reason no retry fixes (unknown or wrong-currency payer account). */
    public static PaymentException ledgerRejected() {
        return new PaymentException("ledger-rejected", HttpStatus.UNPROCESSABLE_ENTITY,
                "the ledger refused this settlement; no money moved");
    }

    public static PaymentException chargePaymentInProgress(UUID paymentId) {
        return new PaymentException("charge-payment-in-progress", HttpStatus.CONFLICT,
                "Pix charge " + paymentId + " is being paid by someone else right now");
    }

    public static PaymentException chargeAlreadyPaid(UUID paymentId) {
        return new PaymentException("charge-already-paid", HttpStatus.CONFLICT, "Pix charge " + paymentId + " is already paid");
    }

    public static PaymentException idempotencyConflict(String key) {
        return new PaymentException("idempotency-conflict", HttpStatus.CONFLICT,
                "idempotency key " + key + " was already used with a different request");
    }

    public static PaymentException idempotencyInProgress(String key) {
        return new PaymentException("idempotency-in-progress", HttpStatus.CONFLICT,
                "a request with idempotency key " + key + " is still being processed; retry shortly");
    }

    public static PaymentException notFound(String detail) {
        return new PaymentException("not-found", HttpStatus.NOT_FOUND, detail);
    }

    public static PaymentException unauthenticated(String detail) {
        return new PaymentException("unauthenticated", HttpStatus.UNAUTHORIZED, detail);
    }

    /** The request's API key does not resolve to an active key and merchant; same 401 as {@code MerchantAuthFilter}. */
    public static PaymentException apiKeyRejected() {
        return new PaymentException("unauthenticated", HttpStatus.UNAUTHORIZED, API_KEY_REJECTED, "Bearer");
    }

    /** The session's user is gone (removed by an owner) between the auth filter and the controller. */
    public static PaymentException sessionRejected() {
        return new PaymentException("unauthenticated", HttpStatus.UNAUTHORIZED, SESSION_REJECTED, "Bearer");
    }

    public static PaymentException merchantExists(UUID ledgerAccountId) {
        return new PaymentException("merchant-exists", HttpStatus.CONFLICT,
                "ledger account " + ledgerAccountId + " already belongs to a merchant");
    }

    public static PaymentException apiKeyNotFound(UUID id) {
        return new PaymentException("api-key-not-found", HttpStatus.NOT_FOUND, "API key " + id + " does not exist");
    }

    public static PaymentException lastApiKey() {
        return new PaymentException("last-api-key", HttpStatus.CONFLICT,
                "this is the merchant's only active API key; create another one before revoking it");
    }

    public static PaymentException blockedCardNotFound(UUID id) {
        return new PaymentException("blocked-card-not-found", HttpStatus.NOT_FOUND, "blocked card " + id + " does not exist");
    }

    public static PaymentException paymentLinkNotFound(UUID id) {
        return new PaymentException("payment-link-not-found", HttpStatus.NOT_FOUND, "payment link " + id + " does not exist");
    }

    public static PaymentException paymentLinkPaid(UUID id) {
        return new PaymentException("payment-link-paid", HttpStatus.CONFLICT, "payment link " + id + " is already paid");
    }

    public static PaymentException paymentLinkExpired(UUID id) {
        return new PaymentException("payment-link-expired", HttpStatus.CONFLICT, "payment link " + id + " has expired");
    }

    public static PaymentException paymentLinkPaymentInProgress(UUID id) {
        return new PaymentException("payment-link-payment-in-progress", HttpStatus.CONFLICT,
                "a payment of link " + id + " is being processed; try again in a few seconds");
    }

    public static PaymentException endpointLimit(int max) {
        return new PaymentException("endpoint-limit", HttpStatus.CONFLICT,
                "a merchant can have at most " + max + " webhook endpoints; delete one first");
    }

    public static PaymentException endpointNotFound(UUID id) {
        return new PaymentException("endpoint-not-found", HttpStatus.NOT_FOUND, "webhook endpoint " + id + " does not exist");
    }

    public static PaymentException deliveryNotFound(UUID id) {
        return new PaymentException("delivery-not-found", HttpStatus.NOT_FOUND, "webhook delivery " + id + " does not exist");
    }

    public static PaymentException deliveryNotRetryable(UUID id, Object status) {
        return new PaymentException("invalid-state", HttpStatus.CONFLICT,
                "webhook delivery " + id + " is " + status + "; only FAILED deliveries of an existing endpoint can be retried");
    }

    /** Same answer for an unknown e-mail address and a wrong password, so sign-in does not reveal who has an account. */
    public static PaymentException invalidCredentials() {
        return new PaymentException("invalid-credentials", HttpStatus.UNAUTHORIZED, "e-mail address or password is wrong");
    }

    public static PaymentException tooManyAttempts(Duration wait) {
        long seconds = Math.max(1, (wait.toMillis() + 999) / 1000);
        return new PaymentException("too-many-attempts", HttpStatus.TOO_MANY_REQUESTS,
                "too many failed sign-ins; try again in " + Math.max(1, (seconds + 59) / 60) + " minutes", null, seconds);
    }

    public static PaymentException forbidden(String detail) {
        return new PaymentException("forbidden", HttpStatus.FORBIDDEN, detail);
    }

    public static PaymentException emailTaken(String email) {
        return new PaymentException("email-taken", HttpStatus.CONFLICT, email + " already has a Vintém dashboard user");
    }

    public static PaymentException inviteNotFound() {
        return new PaymentException("invite-not-found", HttpStatus.NOT_FOUND,
                "this invite does not exist, was revoked or accepted, or has expired");
    }

    public static PaymentException memberNotFound(UUID id) {
        return new PaymentException("member-not-found", HttpStatus.NOT_FOUND, "team member " + id + " does not exist");
    }

    public static PaymentException lastOwner() {
        return new PaymentException("last-owner", HttpStatus.CONFLICT,
                "this is the merchant's only owner; make someone else an owner first");
    }
}
