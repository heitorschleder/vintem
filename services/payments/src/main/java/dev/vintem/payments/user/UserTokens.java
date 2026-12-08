package dev.vintem.payments.user;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;

/**
 * Opaque secrets for dashboard users: session tokens ({@code vs_}) and invite tokens ({@code vi_}), each 32
 * random bytes in base64url. Only their SHA-256 is stored; they are random, so a slow hash would add nothing.
 */
public final class UserTokens {

    static final String SESSION_PREFIX = "vs_";
    static final String INVITE_PREFIX = "vi_";
    private static final int LENGTH = 3 + 43;
    private static final SecureRandom RANDOM = new SecureRandom();

    private UserTokens() {}

    public static String session() {
        return generate(SESSION_PREFIX);
    }

    public static String invite() {
        return generate(INVITE_PREFIX);
    }

    public static boolean looksLikeSession(String token) {
        return token != null && token.length() == LENGTH && token.startsWith(SESSION_PREFIX);
    }

    public static boolean looksLikeInvite(String token) {
        return token != null && token.length() == LENGTH && token.startsWith(INVITE_PREFIX);
    }

    public static String hash(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required by every Java platform", e);
        }
    }

    /** E-mail addresses are compared without surrounding spaces and case-insensitively. */
    public static String normalizeEmail(String email) {
        return email.strip().toLowerCase(Locale.ROOT);
    }

    private static String generate(String prefix) {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return prefix + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
