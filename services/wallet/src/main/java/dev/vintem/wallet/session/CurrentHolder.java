package dev.vintem.wallet.session;

/** Request attributes set by {@link SessionAuthFilter}. */
public final class CurrentHolder {

    /** The {@code Holder} the request acts for. */
    public static final String ATTRIBUTE = "vintem.holder";
    /** The id of the session that authenticated the request. */
    public static final String SESSION = "vintem.session";

    private CurrentHolder() {}
}
