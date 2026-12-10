package dev.phasecore.ui.screen;

import dev.phasecore.Features;
import dev.phasecore.module.Module;
import dev.phasecore.module.ModuleCategory;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.core.Motion;
import dev.phasecore.ui.render.Gfx;
import dev.phasecore.visual.ChinaHat;
import dev.phasecore.visual.CirclePool;
import dev.phasecore.visual.JumpCircles;
import dev.phasecore.visual.Mascot;
import dev.phasecore.visual.MoonLight;
import net.minecraft.util.math.MathHelper;

/**
 * The live view of the Character modules on the model of the Pult: the hat on the head, the ribbon of the trail, the
 * rings of a jump at the feet and the mascot by the shoulder, lit from the same side as in the world. Drawn in the
 * units of the inspector with the settings the player has now, so every change shows at once.
 */
final class CharacterPreview {
    private static final int HAT_SLICES = 18;
    private static final int TRAIL_POINTS = 18;
    private final float[] xs = new float[4];
    private final float[] ys = new float[4];

    /** @param ph the model's height (1.8 blocks) in inspector units */
    void draw(Gfx g, Module m, float cx, float feet, float ph) {
        if (m == null || m.category() != ModuleCategory.CHARACTER) {
            return;
        }
        float unit = ph / 1.8f;
        if (m == Features.jumpCircles) {
            g.pushAlpha(m.isActive() ? 1f : 0.6f);
            circles(g, cx, feet, unit);
            g.popAlpha();
        }
        if (m == Features.trails) {
            g.pushAlpha(m.isActive() ? 1f : 0.6f);
            trail(g, cx, feet, unit);
            g.popAlpha();
        }
        if (m == Features.chinaHat) {
            g.pushAlpha(m.isActive() ? 1f : 0.6f);
            hat(g, cx, feet - 1.875f * unit, unit);
            g.popAlpha();
        }
        // the mascot keeps the player company on every Character tile while it is chosen
        boolean own = m == Features.mascot;
        if (Features.mascot != null && (own || Features.on(Features.mascot))) {
            String kind = Features.mascot.chosen();
            Mascot.Look look = Mascot.look(kind);
            if (look != null) {
                g.pushAlpha(Features.mascot.isActive() ? 1f : 0.6f);
                mascot(g, cx - 0.66f * unit, feet - 1.62f * unit, unit, look);
                g.popAlpha();
            }
        }
    }

    /** A shallow cone seen a little from above: vertical slices from the night side (left) to the lit side (right). */
    private void hat(Gfx g, float cx, float top, float unit) {
        int accent = Features.chinaHat.color();
        float a = Features.chinaHat.opacity();
        float k = Features.chinaHat.size();
        float r = ChinaHat.RADIUS * k * unit;
        float h = ChinaHat.HEIGHT * k * unit;
        float ry = r * 0.26f;
        float base = top + 0.02f * unit;
        float apex = base - h;
        for (int i = 0; i < HAT_SLICES; i++) {
            float u0 = -1f + 2f * i / HAT_SLICES;
            float u1 = -1f + 2f * (i + 1) / HAT_SLICES;
            float lit = MoonLight.terminator((u0 + u1) * 0.5f * 0.9f + 0.1f);
            int c = Colors.withAlpha(MoonLight.shade(accent, lit), a * (0.62f + 0.38f * lit));
            // the slopes meet at the tip (the slices split exactly there), the near half of the brim closes them below
            xs[0] = cx + u0 * r;
            ys[0] = apex + (base - apex) * Math.abs(u0);
            xs[1] = cx + u1 * r;
            ys[1] = apex + (base - apex) * Math.abs(u1);
            xs[2] = cx + u1 * r;
            ys[2] = base + ry * (float) Math.sqrt(Math.max(0f, 1f - u1 * u1));
            xs[3] = cx + u0 * r;
            ys[3] = base + ry * (float) Math.sqrt(Math.max(0f, 1f - u0 * u0));
            g.polygon(xs, ys, 4, c);
        }
        // the brim: the near half of the rim ellipse, warm where the light falls
        g.orbit(cx, base, r + 0.02f * unit, ry + 0.01f * unit, 0f, g.px() * 1.6f,
                Colors.withAlpha(Colors.lerp(accent, Colors.MOONLIGHT, 0.35f), Math.min(1f, a + 0.35f)), 0.3f);
    }

    /** A ribbon that curls away behind the model, accent at the start fading to bone. */
    private void trail(Gfx g, float cx, float feet, float unit) {
        int accent = Features.trails.color();
        boolean fromFeet = Features.trails.fromFeet();
        float len = Math.min(Features.trails.length(), 4f) / 4f;
        float w = Features.trails.width() * unit;
        float t = Motion.reduced() ? 0f : Motion.seconds();
        float y0 = fromFeet ? feet - 0.06f * unit : feet - 1.0f * unit;
        float x0 = cx + 0.12f * unit;
        float px = x0;
        float py = y0;
        float pw = w * 0.5f;
        for (int i = 1; i <= TRAIL_POINTS; i++) {
            float u = i / (float) TRAIL_POINTS;
            float x = x0 + u * len * 2.6f * unit;
            float y = y0 - u * len * (fromFeet ? 0.25f : 0.5f) * unit + 0.12f * unit * MathHelper.sin(u * 5f - t * 2.2f) * u;
            float hw = w * 0.5f * (1f - 0.75f * u);
            float fade = (float) Math.pow(1f - u, 1.3f);
            int base = Colors.lerp(accent, Colors.BONE, u * 0.85f);
            // upper edge faces the light: warm; lower edge on the night side
            xs[0] = px;
            ys[0] = py - pw;
            xs[1] = x;
            ys[1] = y - hw;
            xs[2] = x;
            ys[2] = y;
            xs[3] = px;
            ys[3] = py;
            g.polygon(xs, ys, 4, Colors.withAlpha(MoonLight.shade(base, 0.9f), 0.85f * fade));
            xs[0] = px;
            ys[0] = py;
            xs[1] = x;
            ys[1] = y;
            xs[2] = x;
            ys[2] = y + hw;
            xs[3] = px;
            ys[3] = py + pw;
            g.polygon(xs, ys, 4, Colors.withAlpha(MoonLight.shade(base, 0.3f), 0.6f * fade));
            px = x;
            py = y;
            pw = hw;
        }
    }

    /** Two rings spreading at the feet in turn, the lit side to the right. */
    private void circles(Gfx g, float cx, float feet, float unit) {
        int accent = Features.jumpCircles.color();
        float k = Features.jumpCircles.size();
        float cycle = CirclePool.LIFE_MS / 1000f + 0.5f;
        for (int n = 0; n < 2; n++) {
            float t = Motion.reduced() ? 0.3f : (Motion.seconds() + n * cycle * 0.5f) % cycle;
            float p = t / (CirclePool.LIFE_MS / 1000f);
            if (p > 1f) {
                continue;
            }
            float grow = Motion.reduced() ? 1f : CirclePool.grow(p);
            float r = JumpCircles.RADIUS * k * unit * (0.18f + 0.82f * grow);
            float alpha = CirclePool.fade(p);
            float th = Math.max(g.px() * 1.4f, 0.07f * k * unit * (1f - 0.45f * grow) * 0.6f);
            g.orbit(cx, feet, r, r * 0.3f, 0f, th, Colors.withAlpha(MoonLight.shade(accent, 0.85f), alpha), 0f);
            if (Features.jumpCircles.arc()) {
                // the head of the lit arc, as on the target orbit
                g.circle(cx + r, feet, Math.max(g.px() * 1.6f, th * 0.9f), Colors.withAlpha(Colors.MOONLIGHT, alpha));
            }
        }
    }

    /** The mascot by the shoulder: a small moon in its phase with two eyes, bobbing slowly. */
    private void mascot(Gfx g, float x, float y, float unit, Mascot.Look look) {
        float r = Mascot.RADIUS * Features.mascot.size() * unit;
        float bob = Motion.reduced() ? 0f : 0.06f * unit * MathHelper.sin(Motion.seconds() * 1.7f);
        float cy = y + bob;
        g.glow(x, cy + r * 1.6f, r * 1.2f, r * 0.35f, Colors.withAlpha(Colors.NIGHT, 0.35f));
        g.moonPhase(x, cy, r, 0.58f, false, look.day(), look.night());
        float ex = r * 0.3f;
        float ey = cy - r * 0.12f;
        float ew = r * 0.1f;
        float eh = r * 0.16f;
        g.ellipse(x - ex, ey, ew, eh, look.eyes(), look.eyes());
        g.ellipse(x + ex, ey, ew, eh, look.eyes(), look.eyes());
    }
}
