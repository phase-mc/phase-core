package dev.phasecore.hud;

import dev.phasecore.ui.core.Easing;

/**
 * Timing of the Island: how far the capsule is open while a notice is shown. Pure math on real milliseconds (the
 * shared clock of {@code Motion}), so the capsule moves the same at any frame rate.
 *
 * <p>A notice grows the capsule out of its resting size with ease-out cubic, holds it, and folds it back with
 * ease-out cubic in the last part of its time; the next notice in the queue starts from the resting size again.
 */
public final class IslandTiming {
    /** Events of the Island (totem, win, screenshot) stay this long. */
    public static final double EVENT_MS = 2500.0;
    /** Growth from the resting pill to the full capsule. */
    public static final float OPEN_MS = 420f;
    /** Folding back at the end. */
    public static final float CLOSE_MS = 380f;
    /** Share of the opening after which the text starts to show. */
    public static final float CONTENT_FROM = 0.6f;

    private IslandTiming() {
    }

    /** How far the capsule is open, 0..1, for a notice shown {@code elapsed} ms of its {@code duration}. */
    public static float expansion(double elapsed, double duration) {
        if (!(duration > 0.0) || elapsed < 0.0 || elapsed >= duration) {
            return 0f;
        }
        double open = Math.min(OPEN_MS, duration / 2.0);
        double close = Math.min(CLOSE_MS, duration / 2.0);
        if (elapsed < open) {
            return Easing.outCubic((float) (elapsed / open));
        }
        double left = duration - elapsed;
        if (left < close) {
            return 1f - Easing.outCubic((float) (1.0 - left / close));
        }
        return 1f;
    }

    /** Opacity of the notice's text: it shows once the capsule is mostly open and leaves before it folds. */
    public static float content(float expansion) {
        return Easing.clamp01((expansion - CONTENT_FROM) / (1f - CONTENT_FROM));
    }

    /** Width between the resting pill and the full capsule. */
    public static float width(float rest, float full, float expansion) {
        return rest + (full - rest) * Easing.clamp01(expansion);
    }

    /**
     * Elapsed time to keep when a notice replaces the one on screen: the capsule stays open instead of folding and
     * growing again, and a notice that is still opening keeps opening.
     */
    public static double keepOpen(double elapsed) {
        return elapsed < 0.0 ? -1.0 : Math.min(elapsed, OPEN_MS);
    }
}
