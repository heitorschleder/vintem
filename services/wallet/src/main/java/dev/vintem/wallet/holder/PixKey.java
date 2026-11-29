package dev.vintem.wallet.holder;

import java.util.Locale;
import java.util.UUID;

public record PixKey(String key, String type, UUID holderId) {

    /** Keys are stored trimmed, e-mail keys in lower case. */
    public static String normalize(String key) {
        String trimmed = key.trim();
        return trimmed.contains("@") ? trimmed.toLowerCase(Locale.ROOT) : trimmed;
    }
}
