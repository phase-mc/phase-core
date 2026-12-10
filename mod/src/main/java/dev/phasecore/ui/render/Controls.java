package dev.phasecore.ui.render;

import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.core.ThemeAccent;

/**
 * Looks of the base controls of the "Terminator" system, drawn from their state (hover, animation progress).
 * Interaction and layout live in {@code dev.phasecore.ui.W}; everything here only paints. The accent is the
 * active {@link ThemeAccent}; text on accent fills is {@link Colors#ON_SUN}.
 */
public final class Controls {
    /** Travel of the switch knob, ms. */
    public static final float SWITCH_MS = 320f;
    /** Segmented control radius: 8 launcher px. */
    public static final float SEGMENT_R = 4f;
    /** Slider track thickness: 2 launcher px. */
    public static final float TRACK = 1f;
    /** Radius of the slider knob. */
    public static final float KNOB_R = 3.6f;

    private Controls() {
    }

    /**
     * Phase switch: a pill track ({@code surface-3} with an edge; on: accent at 30 % with an accent edge at 55 %)
     * and a moon for the knob. Off it is a night disc in a bone ring at 40 %; on the way across the moon waxes,
     * on it is a full moon.
     *
     * @param t 0 off .. 1 on, animated over {@link #SWITCH_MS}
     */
    public static void phaseSwitch(Gfx g, float x, float y, float w, float h, float t, float hover) {
        int accent = ThemeAccent.current();
        float r = h / 2f;
        g.round(x, y, w, h, r, Colors.lerp(Colors.SURFACE_3, Colors.withAlpha(accent, 0.30f), t));
        int offEdge = Colors.withAlpha(Colors.BONE, 0.10f + 0.08f * hover);
        g.stroke(x, y, w, h, r, g.px(), Colors.lerp(offEdge, Colors.withAlpha(accent, 0.55f), t));
        float kr = r - 1.6f;
        float kx = x + r + (w - h) * t;
        float ky = y + r;
        g.moonPhase(kx, ky, kr, t, false, Colors.MOONLIGHT, Colors.NIGHT);
        if (t < 1f) {
            g.ring(kx, ky, kr, g.px() * 1.5f, Colors.withAlpha(Colors.BONE, 0.40f * (1f - t)));
        }
    }

    /**
     * Slider: a 2 px track, the filled part in the accent and a small half-lit moon for the knob.
     *
     * @param cy centre line of the track
     */
    public static void slider(Gfx g, float x, float cy, float w, float fraction, float hover) {
        int accent = ThemeAccent.current();
        float f = MoonPhase.clamp01(fraction);
        float ty = g.snap(cy - TRACK / 2f);
        g.rect(g.snap(x), ty, g.snap(x + w) - g.snap(x), TRACK, Colors.withAlpha(Colors.BONE, 0.14f));
        float fill = g.snap(x + w * f) - g.snap(x);
        if (fill > 0f) {
            g.rect(g.snap(x), ty, fill, TRACK, accent);
        }
        float kx = x + w * f;
        if (hover > 0.01f) {
            g.circle(kx, cy, KNOB_R + 3.5f * hover, Colors.withAlpha(accent, 0.16f * hover));
        }
        knob(g, kx, cy, KNOB_R + 0.4f * hover);
    }

    /** The slider knob: a night disc with its right half lit, in a bone ring. */
    public static void knob(Gfx g, float cx, float cy, float r) {
        g.moonPhase(cx, cy, r, 0.5f, false, Colors.MOONLIGHT, Colors.NIGHT);
        g.ring(cx, cy, r, g.px() * 1.5f, Colors.withAlpha(Colors.BONE, 0.40f));
    }

    /** Segmented control: the night underlay. */
    public static void segmentTrack(Gfx g, float x, float y, float w, float h) {
        g.round(x, y, w, h, SEGMENT_R, Colors.NIGHT);
        g.stroke(x, y, w, h, SEGMENT_R, g.px(), Colors.LINE);
    }

    /** Segmented control: the active segment on {@code surface-3} with a faint top light. */
    public static void segmentThumb(Gfx g, float x, float y, float w, float h) {
        float r = Math.max(1f, SEGMENT_R - 1f);
        g.round(x, y, w, h, r, Colors.SURFACE_3);
        if (w > r * 2f) {
            g.rect(g.snap(x + r), g.snap(y), w - r * 2f, g.px(), Colors.withAlpha(Colors.BONE, Gfx.RIM_TOP * 1.5f));
        }
    }

    /** Primary action: accent fill (its hover shade on hover) and a soft accent shadow; returns the text colour. */
    public static int primary(Gfx g, float x, float y, float w, float h, float r, float hover) {
        int accent = ThemeAccent.current();
        g.shadow(x + 2, y + 3, w - 4, h - 2, r, 7f, Colors.withAlpha(accent, 0.14f + 0.08f * hover));
        g.round(x, y, w, h, r, Colors.lerp(accent, Colors.hover(accent), hover));
        return Colors.ON_SUN;
    }

    /** Secondary action: bone at 6 % with an inner bone line at 14 %; returns the text colour. */
    public static int secondary(Gfx g, float x, float y, float w, float h, float r, float hover) {
        g.round(x, y, w, h, r, Colors.withAlpha(Colors.BONE, 0.06f + 0.04f * hover));
        g.stroke(x, y, w, h, r, g.px(), Colors.withAlpha(Colors.BONE, 0.14f + 0.10f * hover));
        return Colors.BONE;
    }

    /** Dangerous action: danger at 10 % with an inner danger line at 32 %; returns the text colour. */
    public static int danger(Gfx g, float x, float y, float w, float h, float r, float hover) {
        g.round(x, y, w, h, r, Colors.withAlpha(Colors.DANGER, 0.10f + 0.06f * hover));
        g.stroke(x, y, w, h, r, g.px(), Colors.withAlpha(Colors.DANGER, 0.32f + 0.18f * hover));
        return Colors.DANGER_TEXT;
    }
}
