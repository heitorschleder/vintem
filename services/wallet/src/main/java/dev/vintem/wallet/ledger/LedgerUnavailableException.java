package dev.vintem.wallet.ledger;

/** The ledger could not be reached or failed unexpectedly; the call can be retried. */
public class LedgerUnavailableException extends RuntimeException {

    public LedgerUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
