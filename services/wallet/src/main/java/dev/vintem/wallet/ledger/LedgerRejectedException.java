package dev.vintem.wallet.ledger;

/** The ledger refused a request for a reason no retry can fix (wrong account or currency in the data). */
public class LedgerRejectedException extends RuntimeException {

    public LedgerRejectedException(String message, Throwable cause) {
        super(message, cause);
    }
}
