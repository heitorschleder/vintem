package dev.vintem.payments.ledger;

/** The ledger could not be reached or failed unexpectedly; the operation can be retried. */
public class LedgerUnavailableException extends RuntimeException {

    public LedgerUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
