package dev.phasecore.ui.core;

/**
 * Phase design tokens, palette "Regolith" of the "Terminator" system, in ARGB; see docs/design-system.md.
 * Accent fills ({@link #SUN} and the accent themes in {@link ThemeAccent}) are light: text and glyphs on them
 * are always {@link #ON_SUN}.
 */
public final class Colors {
    // ---- night side ------------------------------------------------------------------------------

    /** Canvas, veil over the world. */
    public static final int NIGHT = 0xFF0B0B0D;
    /** Panels, sheets, palettes. */
    public static final int SURFACE_1 = 0xFF131315;
    /** Cards, fields. */
    public static final int SURFACE_2 = 0xFF1A1A1D;
    /** Active segment, switch track. */
    public static final int SURFACE_3 = 0xFF232327;
    /** Console and pause over the world (no blur in the game). */
    public static final int GLASS = 0xDB0F0F11;
    /** Dividers. */
    public static final int LINE = 0x14EDE9E1;
    /** Hover, "drop here" outline. */
    public static final int LINE_STRONG = 0x29EDE9E1;
    /** Main text, lit side of the mark. */
    public static final int BONE = 0xFFEDE9E1;
    /** Secondary text (7.3:1 on night). */
    public static final int DUST = 0xFFA29E96;
    /** Captions (5.1:1 on surface-1). */
    public static final int ASH = 0xFF8A867E;
    /** Primary action, on, selected. */
    public static final int SUN = 0xFFF2B65A;
    public static final int SUN_HOVER = 0xFFF6C572;
    /** Text and glyphs on sun and every accent theme (10:1). */
    public static final int ON_SUN = 0xFF1A1307;
    /** Online, success. */
    public static final int OK = 0xFF5FD39A;
    /** Error, stop, leave. */
    public static final int DANGER = 0xFFFF6B5E;
    /** Warning: low durability, an effect running out, "needs an update". */
    public static final int WARN = 0xFFE8A54B;
    /** Danger text on a danger tint. */
    public static final int DANGER_TEXT = 0xFFFFB3AB;
    /** Accent themes besides sun and bone. */
    public static final int ICE = 0xFF9AD1FF;
    public static final int MINT = 0xFF7FE0B5;
    public static final int CORAL = 0xFFFF8A70;
    /** Full moon: the lit knob of the phase switch. */
    public static final int MOONLIGHT = 0xFFF6E7C9;
    /** Night side of the brand mark. */
    public static final int MARK_DARK = 0x21EDE9E1;
    public static final int SHADOW = 0x66000000;

    /** Swatches of colour settings: the five accent themes, then ok and danger. */
    public static final int[] ACCENTS = {SUN, ICE, MINT, CORAL, BONE, OK, DANGER};

    private Colors() {
    }

    public static int alpha(int argb) {
        return argb >>> 24;
    }

    /** Replaces alpha with {@code a} in [0, 1]. */
    public static int withAlpha(int argb, float a) {
        int ai = Math.round(Easing.clamp01(a) * 255f);
        return (ai << 24) | (argb & 0xFFFFFF);
    }

    /** Multiplies existing alpha by {@code k} in [0, 1]. */
    public static int fade(int argb, float k) {
        if (k >= 1f) {
            return argb;
        }
        int ai = Math.round((argb >>> 24) * Easing.clamp01(k));
        return (ai << 24) | (argb & 0xFFFFFF);
    }

    public static int lerp(int a, int b, float t) {
        t = Easing.clamp01(t);
        int aa = a >>> 24, ar = (a >> 16) & 0xFF, ag = (a >> 8) & 0xFF, ab = a & 0xFF;
        int ba = b >>> 24, br = (b >> 16) & 0xFF, bg = (b >> 8) & 0xFF, bb = b & 0xFF;
        return (Math.round(aa + (ba - aa) * t) << 24)
                | (Math.round(ar + (br - ar) * t) << 16)
                | (Math.round(ag + (bg - ag) * t) << 8)
                | Math.round(ab + (bb - ab) * t);
    }

    /** Parses "#RRGGBB" or "#AARRGGBB"; returns fallback for anything else. */
    public static int parseHex(String hex, int fallback) {
        if (hex == null) {
            return fallback;
        }
        String s = hex.trim();
        if (s.startsWith("#")) {
            s = s.substring(1);
        }
        if (s.length() != 6 && s.length() != 8) {
            return fallback;
        }
        try {
            long v = Long.parseLong(s, 16);
            return s.length() == 6 ? (int) (0xFF000000L | v) : (int) v;
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    /**
     * ABGR texel for the entity overlay texture: tint colour, alpha is the share of the original
     * colour that stays (vanilla hurt red keeps 70%).
     */
    public static int overlayAbgr(int argb, float strength) {
        int keep = Math.round((1f - Easing.clamp01(strength)) * 255f);
        int r = (argb >> 16) & 0xFF;
        int g = (argb >> 8) & 0xFF;
        int b = argb & 0xFF;
        return (keep << 24) | (b << 16) | (g << 8) | r;
    }

    /** Hover shade of an accent fill: the design's sun hover, otherwise a little lighter. */
    public static int hover(int accent) {
        return (accent | 0xFF000000) == SUN ? SUN_HOVER : lerp(accent, 0xFFFFFFFF, 0.14f);
    }

    public static String toHex(int argb) {
        return String.format("#%08X", argb);
    }
}
