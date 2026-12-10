package dev.phasecore.ui.core;

/**
 * Accent theme of the client: the colour that takes the place of {@link Colors#SUN} for the primary action,
 * "on" and "selected", and for every colour set to "by theme". Stored in config.json by id; independent of the
 * sky theme of the backdrop. All accents are light, so text on them is {@link Colors#ON_SUN}.
 * Read every frame, updated on change.
 */
public enum ThemeAccent {
    SUN("sun", Colors.SUN),
    ICE("ice", Colors.ICE),
    MINT("mint", Colors.MINT),
    CORAL("coral", Colors.CORAL),
    BONE("bone", Colors.BONE);

    /** The theme when nothing is stored. */
    public static final ThemeAccent DEFAULT = SUN;

    private static volatile ThemeAccent active = DEFAULT;

    public final String id;
    public final int argb;

    ThemeAccent(String id, int argb) {
        this.id = id;
        this.argb = argb;
    }

    /** ARGB of the active accent. */
    public static int current() {
        return active.argb;
    }

    public static ThemeAccent active() {
        return active;
    }

    public static void set(ThemeAccent theme) {
        active = theme == null ? DEFAULT : theme;
    }

    /** Accent by id; unknown, empty or missing ids give {@link #DEFAULT}. */
    public static ThemeAccent byId(String id) {
        if (id != null) {
            for (ThemeAccent theme : values()) {
                if (theme.id.equals(id)) {
                    return theme;
                }
            }
        }
        return DEFAULT;
    }

    /** True when the id names a theme. */
    public static boolean known(String id) {
        for (ThemeAccent theme : values()) {
            if (theme.id.equals(id)) {
                return true;
            }
        }
        return false;
    }

    /** Hover shade of this accent. */
    public int hover() {
        return Colors.hover(argb);
    }

    public String nameKey() {
        return "phase-core.accent." + id;
    }
}
