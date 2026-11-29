package dev.vintem.payments.pix;

import dev.vintem.payments.payment.PaymentResponse;
import dev.vintem.payments.payment.PaymentService;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/** Sandbox only: plays the payer's bank sending the Pix for a charge. */
@RestController
public class SandboxPixController {

    private final PaymentService payments;

    public SandboxPixController(PaymentService payments) {
        this.payments = payments;
    }

    @PostMapping("/sandbox/pix/{txid}/pay")
    public PaymentResponse pay(@PathVariable String txid) {
        return payments.payPix(txid);
    }
}
