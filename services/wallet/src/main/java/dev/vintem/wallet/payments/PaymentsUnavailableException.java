package dev.vintem.wallet.payments;

/** Payments could not be reached or answered 5xx; a charge payment stays PENDING and a retry is safe. */
public class PaymentsUnavailableException extends RuntimeException {

    public PaymentsUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
