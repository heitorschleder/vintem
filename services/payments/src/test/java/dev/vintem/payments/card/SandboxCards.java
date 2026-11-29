package dev.vintem.payments.card;

/** Luhn-valid sandbox numbers whose last four digits select a decline (listed in the README). */
public final class SandboxCards {

    public static final String APPROVED = "4111111111111111";
    public static final String DO_NOT_HONOR = "4000000000070005";
    public static final String INSUFFICIENT_FUNDS = "4000000000000051";

    private SandboxCards() {}
}
