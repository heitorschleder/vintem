package dev.vintem.payments.link;

import java.util.List;

/** A page of links; {@code hasMore} means a request with {@code startingAfter} = the last id returns more. */
public record PaymentLinkPage(List<PaymentLinkView> data, boolean hasMore) {}
