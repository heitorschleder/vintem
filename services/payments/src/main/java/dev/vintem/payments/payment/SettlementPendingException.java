package dev.vintem.payments.payment;

/**
 * The caller's own wallet settlement is still being posted by another caller (payments' resumer, or a
 * request whose lease has not expired). The money may still move, so the wallet must retry, not give up.
 */
public class SettlementPendingException extends RuntimeException {

    public SettlementPendingException(java.util.UUID paymentId) {
        super("the settlement of Pix charge " + paymentId + " is still being posted; retry with the same reference");
    }
}
