package dev.phasecore.hud;

import dev.phasecore.ui.core.Colors;

/**
 * Look of every HUD plate, chosen once for all widgets in Pult → System → HUD style and stored in config.json by id.
 * Each widget still decides whether it has a plate at all and how dense it is (its own background and opacity).
 * Read every frame, updated on change.
 */
public enum HudLook {
    /** {@code night} at 74 %, small radius. */
    PLATE("plate"),
    /** {@code bone} at 12 % with the rim of light on the lit (right) edge. */
    GLASS("glass"),
    /** No fill: a 2 px bar in the accent on the left, text with a soft shadow. */
    LINE("line");

    public static final HudLook DEFAULT = PLATE;
    /** Fill of the plate look at the default density. */
    public static final float PLATE_ALPHA = 0.74f;
    /** Fill of the glass look at the default density. */
    public static final float GLASS_ALPHA = 0.12f;
    /** The opacity slider value that gives the design's fill; other values scale it. */
    public static final float BASE_DENSITY = 0.8f;
    /** Radius of small plates in GUI pixels: 8 px at GUI scale 4 (1080p), 6 px at 3 (720p). */
    public static final float RADIUS = 2f;
    /** Radius of cards (coordinates, the target card). */
    public static final float CARD_RADIUS = 3f;
    /** Width of the bar of the line look in physical pixels. */
    public static final int BAR_PX = 2;

    private static volatile HudLook active = DEFAULT;

    public final String id;

    HudLook(String id) {
        this.id = id;
    }

    public static HudLook active() {
        return active;
    }

    public static void set(HudLook look) {
        active = look == null ? DEFAULT : look;
    }

    /** Look by id; unknown, empty or missing ids give {@link #DEFAULT}. */
    public static HudLook byId(String id) {
        if (id != null) {
            for (HudLook look : values()) {
                if (look.id.equals(id)) {
                    return look;
                }
            }
        }
        return DEFAULT;
    }

    public static boolean known(String id) {
        for (HudLook look : values()) {
            if (look.id.equals(id)) {
                return true;
            }
        }
        return false;
    }

    public String nameKey() {
        return "phase-core.hud.look." + id;
    }

    /** Density as a share of the design's fill: 1 at {@link #BASE_DENSITY}. */
    public static float strength(float density) {
        if (!Float.isFinite(density) || density <= 0f) {
            return 0f;
        }
        return density / BASE_DENSITY;
    }

    /** ARGB of the fill at a density (the opacity slider); fully clear for the line look. */
    public int fill(float density) {
        float k = strength(density);
        return switch (this) {
            case PLATE -> Colors.withAlpha(Colors.NIGHT, PLATE_ALPHA * k);
            case GLASS -> Colors.withAlpha(Colors.BONE, GLASS_ALPHA * k);
            case LINE -> 0;
        };
    }

    /** Alpha of the accent bar of the line look at a density. */
    public float barAlpha(float density) {
        return this == LINE ? Math.min(1f, strength(density)) : 0f;
    }

    /** Whether the rim of light runs along the lit edge. */
    public boolean rim() {
        return this == GLASS;
    }

    /** Text gets a soft shadow wherever the world shows through: no plate, glass, or the line. */
    public boolean textShadow(boolean plate) {
        return !plate || this != PLATE;
    }

    /** Corner radius of a plate, or of a card when {@code card}; the line look has square ends. */
    public float radius(boolean card) {
        return this == LINE ? 0f : card ? CARD_RADIUS : RADIUS;
    }
}
