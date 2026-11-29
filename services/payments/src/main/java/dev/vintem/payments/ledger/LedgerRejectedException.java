package dev.vintem.payments.ledger;

/** The ledger refused an entry for a reason other than balance; retrying the same entry cannot succeed. */
public class LedgerRejectedException extends RuntimeException {

    public LedgerRejectedException(String message, Throwable cause) {
        super(message, cause);
    }
}
