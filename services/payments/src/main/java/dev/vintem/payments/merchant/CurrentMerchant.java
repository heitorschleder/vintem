package dev.vintem.payments.merchant;

/** Request attribute set by {@link ApiKeyAuthFilter}: the {@link Merchant} the request acts for. */
public final class CurrentMerchant {

    public static final String ATTRIBUTE = "vintem.merchant";

    /** Request attribute: the SHA-256 hash of the API key the request was made with. */
    public static final String KEY_HASH = "vintem.apiKeyHash";

    private CurrentMerchant() {}
}
