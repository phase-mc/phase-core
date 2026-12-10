package dev.phasecore.ui.render;

/**
 * Geometry of the moon phase used by the mark, the phase switch and progress dials (drawn by
 * {@link Gfx#moonPhase}). Pure math, no game classes.
 *
 * <p>The disc is cut into rows. For a row with half chord {@code s} the lit span runs from {@code (1 − 2f)·s}
 * to {@code s} with the light on the right ({@code f}: 0 new moon, 0.5 half, 1 full), so the lit share of the
 * disc is exactly {@code f} and the terminator is a half ellipse. A waning moon is the mirror image.
 */
public final class MoonPhase {
    /** Fullness of the mark outside a world. */
    public static final float MARK = 0.62f;
    /** Points of a row profile at most: four breakpoints and one crossing. */
    public static final int MAX_POINTS = 6;

    private MoonPhase() {
    }

    public static float clamp01(float f) {
        return f <= 0f ? 0f : f >= 1f ? 1f : f;
    }

    /** Half chord of a circle of radius {@code r} at {@code dy} from its centre; 0 outside. */
    public static float halfChord(float r, float dy) {
        float q = r * r - dy * dy;
        return q <= 0f ? 0f : (float) Math.sqrt(q);
    }

    /** Left end of the lit span of a row (light on the right). */
    public static float litFrom(float s, float f) {
        return (1f - 2f * clamp01(f)) * s;
    }

    /** Lit share of the disc for a world moon phase ({@code World.getMoonPhase()}: 0 full, 4 new). */
    public static float fullness(int worldPhase) {
        int p = Math.floorMod(worldPhase, 8);
        return Math.abs(p - 4) / 4f;
    }

    /** True for the waning phases 1–3: the light is on the left. */
    public static boolean waning(int worldPhase) {
        int p = Math.floorMod(worldPhase, 8);
        return p >= 1 && p <= 3;
    }

    /**
     * Coverage profile of the lit part across one row of pixels, light on the right.
     *
     * <p>Within the row {@code [top, bottom]} (offsets from the centre) the limb runs between the smallest and
     * the largest half chord, the terminator between their images {@code (1 − 2f)·s}. Each edge becomes a
     * linear ramp over that range widened by {@code feather / 2} on both sides, and the coverage is the
     * smaller of the two ramps: one pixel of smooth edge where the outline is steep, a long soft edge near
     * the poles, a faint thin line for a young crescent.
     *
     * @param xs receives the x of each profile point, left to right
     * @param alphas receives the coverage at each point, 0..1
     * @return the number of points (0 when nothing of the row is lit)
     */
    public static int row(float r, float top, float bottom, float f, float feather, float[] xs, float[] alphas) {
        if (f <= 0f || bottom <= -r || top >= r) {
            return 0;
        }
        float sTop = halfChord(r, top);
        float sBottom = halfChord(r, bottom);
        float sMin = Math.min(sTop, sBottom);
        float sMax = top <= 0f && bottom >= 0f ? r : Math.max(sTop, sBottom);
        float h = feather * 0.5f;
        float k = 1f - 2f * clamp01(f);
        float upFrom = Math.min(k * sMin, k * sMax) - h;
        float upTo = Math.max(k * sMin, k * sMax) + h;
        float downFrom = sMin - h;
        float downTo = sMax + h;
        // the four breakpoints in order, without an array per row
        float p0 = Math.min(upFrom, downFrom);
        float p3 = Math.max(upTo, downTo);
        float p1 = Math.max(upFrom, downFrom);
        float p2 = Math.min(upTo, downTo);
        if (p1 > p2) {
            float t = p1;
            p1 = p2;
            p2 = t;
        }
        int n = 0;
        float prevX = 0f;
        float prevD = 0f;
        for (int i = 0; i < 4; i++) {
            float x = i == 0 ? p0 : i == 1 ? p1 : i == 2 ? p2 : p3;
            float d = ramp(x, upFrom, upTo) - (1f - ramp(x, downFrom, downTo));
            if (i > 0 && (prevD < 0f && d > 0f || prevD > 0f && d < 0f)) {
                // the two ramps cross between the breakpoints: the profile peaks there
                float t = prevD / (prevD - d);
                float cx = prevX + (x - prevX) * t;
                xs[n] = cx;
                alphas[n] = coverage(cx, upFrom, upTo, downFrom, downTo);
                n++;
            }
            if (n == 0 || x > xs[n - 1]) {
                xs[n] = x;
                alphas[n] = coverage(x, upFrom, upTo, downFrom, downTo);
                n++;
            }
            prevX = x;
            prevD = d;
        }
        boolean lit = false;
        for (int i = 0; i < n; i++) {
            lit |= alphas[i] > 0.002f;
        }
        return lit ? n : 0;
    }

    /** Coverage at {@code x}: the terminator ramp up and the limb ramp down, whichever is lower. */
    static float coverage(float x, float upFrom, float upTo, float downFrom, float downTo) {
        return Math.min(ramp(x, upFrom, upTo), 1f - ramp(x, downFrom, downTo));
    }

    private static float ramp(float x, float from, float to) {
        if (x <= from) {
            return 0f;
        }
        if (x >= to) {
            return 1f;
        }
        return (x - from) / (to - from);
    }
}
