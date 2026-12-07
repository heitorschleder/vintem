package dev.vintem.wallet.payments;

/** Payments refused a call for a reason no retry fixes (wrong token, a malformed request): a configuration bug. */
public class PaymentsRejectedException extends RuntimeException {

    public PaymentsRejectedException(String message, Throwable cause) {
        super(message, cause);
    }
}
