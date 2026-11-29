package dev.vintem.wallet.holder;

import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

public record PixKey(String key, String type, UUID holderId) {

    private static final Pattern CPF = Pattern.compile("\\d{3}\\.?\\d{3}\\.?\\d{3}-?\\d{2}");
    private static final Pattern UUID_SHAPE = Pattern.compile("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}");
    /** Digits with the separators people type in a phone number, optionally after a leading +. */
    private static final Pattern PHONE = Pattern.compile("\\+?[\\d\\s()\\-]+");

    /**
     * The key in its stored form, recognised by shape: a CPF as its 11 digits, a phone as
     * {@code +55} and its digits, a random key and an e-mail in lower case. Anything else is only
     * trimmed. Eleven bare digits are a CPF; a phone typed without +55 needs a separator to be
     * told apart from one, as in {@code (11) 98765-0001}.
     */
    public static String normalize(String key) {
        String trimmed = key.trim();
        if (trimmed.contains("@") || UUID_SHAPE.matcher(trimmed).matches()) {
            return trimmed.toLowerCase(Locale.ROOT);
        }
        if (CPF.matcher(trimmed).matches()) {
            return trimmed.replaceAll("\\D", "");
        }
        if (PHONE.matcher(trimmed).matches()) {
            String digits = trimmed.replaceAll("\\D", "");
            if (trimmed.startsWith("+") || (digits.startsWith("55") && digits.length() >= 12 && digits.length() <= 13)) {
                return "+" + digits;
            }
            if (digits.length() == 10 || digits.length() == 11) {
                return "+55" + digits;
            }
        }
        return trimmed;
    }
}
