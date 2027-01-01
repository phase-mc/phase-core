package dev.phasecore;

/**
 * «Support the author»: a voluntary donation. It gives nothing in return, no feature of the mod looks at it, and nothing
 * ever asks for it by itself. The button opens our own page, which sends the player on to the payment service, so the
 * service can change without a new version of the mod.
 */
public final class Support {
    /** Turned on once the page on the site really leads to a payment service. Until then the mod shows nothing. */
    public static final boolean READY = false;
    private static final String PAGE = "https://core.phase.yeskendir.com/support/";
    private static final String PAGE_EN = "https://core.phase.yeskendir.com/en/support/";

    private Support() {
    }

    public static String page(boolean russian) {
        return russian ? PAGE : PAGE_EN;
    }
}
