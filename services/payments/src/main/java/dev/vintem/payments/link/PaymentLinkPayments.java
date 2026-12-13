package dev.vintem.payments.link;

import dev.vintem.payments.card.CardDetails;
import dev.vintem.payments.error.PaymentException;
import dev.vintem.payments.merchant.Merchant;
import dev.vintem.payments.merchant.MerchantRepository;
import dev.vintem.payments.payment.PaymentResponse;
import dev.vintem.payments.payment.PaymentService;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** The buyer's side of a payment link: read it, get its Pix code, pay it by card (ADR 0023). */
@Service
public class PaymentLinkPayments {

    /** The card payment as the buyer sees it. */
    public record CardResult(PublicPaymentLinkView link, CardPayment payment) {}

    public record CardPayment(String status, String declineReason, String last4) {}

    private final PaymentLinkRepository links;
    private final MerchantRepository merchants;
    private final PaymentService payments;
    private final TransactionTemplate tx;
    private final Clock clock;

    public PaymentLinkPayments(PaymentLinkRepository links, MerchantRepository merchants, PaymentService payments,
            TransactionTemplate tx, Clock clock) {
        this.links = links;
        this.merchants = merchants;
        this.payments = payments;
        this.tx = tx;
        this.clock = clock;
    }

    public PublicPaymentLinkView view(UUID id) {
        return view(links.findById(id).orElseThrow(() -> PaymentException.paymentLinkNotFound(id)));
    }

    /** The link's open Pix charge, created on first request; refused when the link is paid or expired. */
    public PublicPaymentLinkView pix(UUID id) {
        return tx.execute(status -> {
            PaymentLink link = lockPayable(id);
            payments.linkPix(merchant(link), link.id(), link.amountMinor(), link.description(), link.expiresAt());
            return view(link);
        });
    }

    public CardResult card(UUID id, String key, CardDetails card) {
        PaymentLink link = links.findById(id).orElseThrow(() -> PaymentException.paymentLinkNotFound(id));
        PaymentResponse payment = payments.chargeLinkByCard(merchant(link), key, link.id(), link.amountMinor(),
                link.description(), card, () -> lockPayable(id));
        return new CardResult(view(id), new CardPayment(payment.status().name(), payment.declineReason(),
                payment.card() == null ? null : payment.card().last4()));
    }

    private PaymentLink lockPayable(UUID id) {
        PaymentLink link = links.lockById(id).orElseThrow(() -> PaymentException.paymentLinkNotFound(id));
        switch (link.statusAt(clock.instant())) {
            case PAID -> throw PaymentException.paymentLinkPaid(id);
            case EXPIRED -> throw PaymentException.paymentLinkExpired(id);
            case OPEN -> { }
        }
        return link;
    }

    private PublicPaymentLinkView view(PaymentLink link) {
        Instant now = clock.instant();
        PaymentLinkStatus status = link.statusAt(now);
        PublicPaymentLinkView.Pix pix = status != PaymentLinkStatus.OPEN ? null
                : payments.openLinkPix(link.id(), now)
                        .map(charge -> new PublicPaymentLinkView.Pix(charge.pix().copyPaste(), charge.pix().expiresAt()))
                        .orElse(null);
        boolean processing = status == PaymentLinkStatus.OPEN && payments.linkPaymentInProgress(link.id());
        return new PublicPaymentLinkView(link.id(), merchant(link).name(), link.amountMinor(), link.currency(),
                link.description(), status, link.expiresAt(), link.paidAt(), processing, pix);
    }

    private Merchant merchant(PaymentLink link) {
        return merchants.findById(link.merchantId()).orElseThrow();
    }
}
