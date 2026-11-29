package dev.vintem.payments.payment;

import java.util.List;

/** A page of payments; {@code hasMore} means a request with {@code startingAfter} = the last id returns more. */
public record PaymentPage(List<PaymentResponse> data, boolean hasMore) {}
