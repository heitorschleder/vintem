package dev.vintem.payments.card;

/** Luhn-valid sandbox numbers whose last four digits select a decline (listed in the README). */
public final class SandboxCards {

    public static final String APPROVED = "4111111111111111";
    public static final String DO_NOT_HONOR = "4000000000070005";
    public static final String INSUFFICIENT_FUNDS = "4000000000000051";

    private static final java.security.SecureRandom RANDOM = new java.security.SecureRandom();

    private SandboxCards() {}

    /**
     * A random Luhn-valid 16-digit number ending in {@code last4}, so the processor outcome is the same
     * as for the constant but risk history (fingerprint) starts empty.
     */
    public static String fresh(String sandboxNumber) {
        String last4 = sandboxNumber.substring(sandboxNumber.length() - 4);
        int[] digits = new int[16];
        digits[0] = 4;
        for (int i = 1; i < 11; i++) {
            digits[i] = RANDOM.nextInt(10);
        }
        for (int i = 0; i < 4; i++) {
            digits[12 + i] = last4.charAt(i) - '0';
        }
        for (int candidate = 0; candidate < 10; candidate++) {
            digits[11] = candidate;
            StringBuilder number = new StringBuilder();
            for (int d : digits) {
                number.append(d);
            }
            if (Luhn.isValid(number.toString())) {
                return number.toString();
            }
        }
        throw new IllegalStateException("one digit position always yields a Luhn-valid number");
    }
}
