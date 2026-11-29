package dev.vintem.payments.merchant;

/** Request attribute set by {@link ApiKeyAuthFilter}: the {@link Merchant} the request acts for. */
public final class CurrentMerchant {

    public static final String ATTRIBUTE = "vintem.merchant";

    private CurrentMerchant() {}
}
