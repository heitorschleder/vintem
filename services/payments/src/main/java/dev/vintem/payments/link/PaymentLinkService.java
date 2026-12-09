package dev.vintem.payments.link;

import dev.vintem.payments.error.PaymentException;
import dev.vintem.payments.merchant.Merchant;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;

/** The merchant's side of payment links: create, list, read (ADR 0023). */
@Service
public class PaymentLinkService {

    private static final String CURRENCY = "BRL";
    private static final Duration MAX_LIFETIME = Duration.ofDays(365);
    private static final int MAX_PAGE = 100;

    private final PaymentLinkRepository links;
    private final PaymentLinkProperties properties;
    private final Clock clock;

    public PaymentLinkService(PaymentLinkRepository links, PaymentLinkProperties properties, Clock clock) {
        this.links = links;
        this.properties = properties;
        this.clock = clock;
    }

    public PaymentLinkView create(Merchant merchant, CreatePaymentLinkRequest request) {
        if (!CURRENCY.equals(request.currency())) {
            throw PaymentException.unsupportedCurrency(request.currency());
        }
        Instant now = clock.instant();
        Instant expiresAt = request.expiresAt();
        if (expiresAt != null && !expiresAt.isAfter(now)) {
            throw PaymentException.validation("expiresAt must be in the future");
        }
        if (expiresAt != null && expiresAt.isAfter(now.plus(MAX_LIFETIME))) {
            throw PaymentException.validation("expiresAt must be at most 365 days from now");
        }
        var link = new PaymentLink(UUID.randomUUID(), merchant.id(), request.amountMinor(), request.currency(),
                request.description().strip(), expiresAt, PaymentLinkStatus.OPEN, null, null, now);
        links.insert(link);
        return view(link, now);
    }

    public PaymentLinkView get(Merchant merchant, UUID id) {
        return view(owned(merchant, id), clock.instant());
    }

    public PaymentLinkPage list(Merchant merchant, int limit, UUID startingAfter) {
        if (limit < 1 || limit > MAX_PAGE) {
            throw PaymentException.validation("limit must be between 1 and " + MAX_PAGE);
        }
        PaymentLink cursor = startingAfter == null ? null : owned(merchant, startingAfter);
        List<PaymentLink> rows = links.page(merchant.id(), cursor, limit + 1);
        Instant now = clock.instant();
        return new PaymentLinkPage(rows.stream().limit(limit).map(link -> view(link, now)).toList(), rows.size() > limit);
    }

    PaymentLinkView view(PaymentLink link, Instant now) {
        return PaymentLinkView.of(link, now, properties.publicBaseUrl());
    }

    /** Another merchant's link is reported as missing, as payments are. */
    private PaymentLink owned(Merchant merchant, UUID id) {
        return links.findById(id)
                .filter(link -> link.merchantId().equals(merchant.id()))
                .orElseThrow(() -> PaymentException.paymentLinkNotFound(id));
    }
}
