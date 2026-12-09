package dev.vintem.payments.merchant;

import dev.vintem.payments.user.Role;
import java.util.UUID;

/** Request attributes set by {@link MerchantAuthFilter}: the {@link Merchant} the request acts for, and who is calling. */
public final class CurrentMerchant {

    public static final String ATTRIBUTE = "vintem.merchant";

    /** Request attribute: the SHA-256 hash of the API key the request was made with (API key callers only). */
    public static final String KEY_HASH = "vintem.apiKeyHash";

    /** Request attribute: the {@link Caller}. */
    public static final String CALLER = "vintem.caller";

    /** A server with an API key, or a person signed in to the dashboard. */
    public sealed interface Caller {
        record ApiKey(String hash) implements Caller {}

        record User(UUID userId, UUID sessionId, Role role) implements Caller {}
    }

    private CurrentMerchant() {}
}
