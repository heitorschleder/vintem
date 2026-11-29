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
}
