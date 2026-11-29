package dev.vintem.payments.card;

/** The mod-10 check digit used by payment card numbers. */
public final class Luhn {

    private Luhn() {}

    public static boolean isValid(String number) {
        return number.matches("\\d{12,19}") && sum(number) % 10 == 0;
    }

    /** Sum with every second digit doubled, counted from the right after the check digit. */
    private static int sum(String digits) {
        int sum = 0;
        boolean doubled = false;
        for (int i = digits.length() - 1; i >= 0; i--) {
            int digit = digits.charAt(i) - '0';
            if (doubled) {
                digit *= 2;
                if (digit > 9) {
                    digit -= 9;
                }
            }
            sum += digit;
            doubled = !doubled;
        }
        return sum;
    }
}
