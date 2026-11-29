package dev.vintem.ledger.error;

import java.util.UUID;
import org.springframework.http.HttpStatus;

/** A business rule violation, rendered as RFC 7807 problem+json by {@link ProblemHandler}. */
public class LedgerException extends RuntimeException {

    private final String slug;
    private final HttpStatus status;

    private LedgerException(String slug, HttpStatus status, String detail) {
        super(detail);
        this.slug = slug;
        this.status = status;
    }

    public String slug() {
        return slug;
    }

    public HttpStatus status() {
        return status;
    }

    public static LedgerException validation(String detail) {
        return new LedgerException("validation", HttpStatus.UNPROCESSABLE_ENTITY, detail);
    }

    public static LedgerException accountNotFound(UUID id) {
        return new LedgerException("account-not-found", HttpStatus.NOT_FOUND, "account " + id + " does not exist");
    }

    public static LedgerException duplicateAccountCode(String code) {
        return new LedgerException("duplicate-account-code", HttpStatus.CONFLICT, "account code " + code + " is already in use");
    }

    public static LedgerException entryNotFound(UUID id) {
        return new LedgerException("entry-not-found", HttpStatus.NOT_FOUND, "journal entry " + id + " does not exist");
    }

    public static LedgerException unknownAccountInEntry(UUID id) {
        return new LedgerException("account-not-found", HttpStatus.UNPROCESSABLE_ENTITY, "account " + id + " does not exist");
    }

    public static LedgerException unbalancedEntry(String currency, long net) {
        return new LedgerException("unbalanced-entry", HttpStatus.UNPROCESSABLE_ENTITY,
                "debits and credits in " + currency + " differ by " + net + " minor units");
    }

    public static LedgerException currencyMismatch(UUID accountId, String accountCurrency, String postingCurrency) {
        return new LedgerException("currency-mismatch", HttpStatus.UNPROCESSABLE_ENTITY,
                "account " + accountId + " holds " + accountCurrency + ", posting is in " + postingCurrency);
    }

    public static LedgerException insufficientBalance(UUID accountId) {
        return new LedgerException("insufficient-balance", HttpStatus.UNPROCESSABLE_ENTITY,
                "account " + accountId + " does not have enough balance for this entry");
    }

    public static LedgerException idempotencyConflict(String key) {
        return new LedgerException("idempotency-conflict", HttpStatus.CONFLICT,
                "idempotency key " + key + " was already used with a different request");
    }

    public static LedgerException invalidIdempotencyKey(int maxLength) {
        return new LedgerException("validation", HttpStatus.BAD_REQUEST,
                "Idempotency-Key must be 1 to " + maxLength + " non-blank characters");
    }
}
