package dev.phasecore.visual;

import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.render.Gfx;

/** Progress as a waxing moon: new moon at 0, full moon at 1. The shared look of every Phase progress in the world HUD. */
public final class MoonDial {
    /** From this radius on there is room for a glow that grows towards the full moon. */
    private static final float DETAILED = 6f;

    private MoonDial() {
    }

    public static void draw(Gfx g, float cx, float cy, float r, float progress, int color) {
        float p = Math.max(0f, Math.min(1f, progress));
        if (r >= DETAILED) {
            float full = Math.max(0f, (p - 0.85f) / 0.15f);
            g.glow(cx, cy, r * 1.5f, r * 1.5f, Colors.withAlpha(color, 0.12f + 0.25f * full));
        }
        g.circle(cx, cy, r + g.px(), Colors.withAlpha(Colors.NIGHT, 0.62f));
        g.ring(cx, cy, r + g.px(), Math.max(g.px(), r * 0.09f), Colors.withAlpha(color, 0.35f));
        g.moonPhase(cx, cy, r * 0.8f, p, false, color, Colors.withAlpha(color, 0.12f));
    }
}
