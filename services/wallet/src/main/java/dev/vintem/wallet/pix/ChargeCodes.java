package dev.vintem.wallet.pix;

import dev.vintem.pix.BrCode;
import dev.vintem.wallet.error.WalletException;
import dev.vintem.wallet.holder.PixKey;
import dev.vintem.wallet.payments.PaymentsClient;
import dev.vintem.wallet.payments.PaymentsProperties;
import org.springframework.stereotype.Component;

/**
 * Tells a merchant's Pix charge from a holder's code. Payments writes its own receiver key into every
 * charge (one key for the whole sandbox) and the charge's txid; the merchant, amount and status come
 * from payments, never from the pasted text.
 */
@Component
public class ChargeCodes {

    /** The txid of a static code, which is not tied to any charge. */
    private static final String NO_TXID = "***";

    private final PaymentsClient payments;
    private final String chargeKey;

    public ChargeCodes(PaymentsClient payments, PaymentsProperties properties) {
        this.payments = payments;
        this.chargeKey = PixKey.normalize(properties.pixKey());
    }

    public boolean isCharge(BrCode.Parsed code) {
        return chargeKey.equals(PixKey.normalize(code.key()));
    }

    /** The charge the code points at; {@code charge-not-found} for a code without a txid payments knows. */
    public PaymentsClient.Charge lookUp(BrCode.Parsed code) {
        if (code.txid() == null || code.txid().equals(NO_TXID)) {
            throw WalletException.chargeNotFound();
        }
        return payments.charge(code.txid());
    }
}
