package dev.vintem.payments.link;

import dev.vintem.payments.outbox.PaymentEvents;
import dev.vintem.payments.payment.PaymentResponse;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Turns a payment link PAID when one of its payments is captured or settled, in the operation's own transaction,
 * and queues {@code payment_link.paid} (ADR 0023). The card path, the sandbox bank, the wallet rail and the
 * pending-operation resumer all finish operations through {@code OperationCompleter}, so they all end here.
 */
@Component
public class LinkSettlement {

    public static final String PAID_EVENT = "payment_link.paid";
    private static final Logger log = LoggerFactory.getLogger(LinkSettlement.class);

    private final PaymentLinkRepository links;
    private final PaymentLinkService service;
    private final PaymentEvents outbox;
    private final JdbcClient jdbc;

    public LinkSettlement(PaymentLinkRepository links, PaymentLinkService service, PaymentEvents outbox, JdbcClient jdbc) {
        this.links = links;
        this.service = service;
        this.outbox = outbox;
        this.jdbc = jdbc;
    }

    /**
     * Locks the link of the payment, if it has one. Called before the payment row is locked: every path that
     * touches both locks the link first, so a card payment and a settlement of the same link cannot deadlock.
     */
    public void lockLinkOf(UUID paymentId) {
        jdbc.sql("""
                        SELECT l.id FROM payment_link l JOIN payment p ON p.payment_link_id = l.id
                        WHERE p.id = :payment FOR UPDATE OF l
                        """)
                .param("payment", paymentId)
                .query(UUID.class)
                .optional();
    }

    /** {@code payment} has just been captured or settled. */
    public void paid(PaymentResponse payment, Instant now) {
        var link = links.markPaid(payment.id(), now);
        if (link.isPresent()) {
            outbox.append(PAID_EVENT, payment, now, Map.of("paymentLink", service.view(link.get(), now)));
        } else if (links.isLinkPayment(payment.id())) {
            // Only a manual capture of an old authorization can get here: the merchant refunds one of the two.
            log.warn("payment {} was captured for a payment link that another payment already paid", payment.id());
        }
    }
}
