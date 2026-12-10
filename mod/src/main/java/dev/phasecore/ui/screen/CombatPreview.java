package dev.phasecore.ui.screen;

import dev.phasecore.Features;
import dev.phasecore.module.Module;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.core.Motion;
import dev.phasecore.ui.core.ThemeAccent;
import dev.phasecore.ui.render.Gfx;
import dev.phasecore.ui.render.Icons;
import dev.phasecore.ui.render.Icons.Icon;
import net.minecraft.util.math.MathHelper;

/**
 * The live view of the Combat modules on the model of the Pult: the target mark in its mode, a loop of the hit
 * particles, the totem burst, the friend's mark and the sound. Drawn in the units of the inspector, with the settings
 * the player has now, so every change shows at once.
 */
final class CombatPreview {
    private final float[] xs = new float[4];
    private final float[] ys = new float[4];

    void draw(Gfx g, Module m, float cx, float feet, float ph) {
        if (m == null || !(m == Features.targetRender || m == Features.hitParticles || m == Features.totem
                || m == Features.friends || m == Features.hitSounds)) {
            return;
        }
        g.pushAlpha(m.isActive() ? 1f : 0.6f);
        if (m == Features.targetRender) {
            target(g, cx, feet, ph);
        } else if (m == Features.hitParticles) {
            particles(g, cx + ph * 0.16f, feet - ph * 0.62f, ph / 1.8f);
        } else if (m == Features.totem) {
            totem(g, cx, feet - ph * 0.55f, ph / 1.8f);
        } else if (m == Features.friends) {
            int c = Features.friends.color();
            float bob = Motion.reduced() ? 0f : ph * 0.012f * MathHelper.sin(Motion.seconds() * 2f);
            // beside the head rather than over it: the stage is short above the doll
            g.crescent(cx + ph * 0.24f, feet - ph * 0.9f + bob, ph * 0.055f, 0.7f, (float) Math.PI, c);
        } else {
            sound(g, cx + ph * 0.34f, feet - ph * 0.86f, ph);
        }
        g.popAlpha();
    }

    private static int edge(int c) {
        return Colors.lerp(c, Colors.MOONLIGHT, 0.55f);
    }

    private void target(Gfx g, float cx, float feet, float ph) {
        int c = Features.targetRender.color();
        float k = Features.targetRender.size();
        float t = Motion.reduced() ? 0f : Motion.seconds() * Features.targetRender.speed();
        switch (Features.targetRender.mode()) {
            case "crescent" -> {
                float r = ph * 0.6f * k;
                float cy = feet - ph * 0.53f;
                float sway = (float) Math.toRadians(35f + 18f * MathHelper.sin(t * 1.3f));
                g.crescent(cx, cy, r, 0.16f, (float) Math.PI - sway, Colors.withAlpha(c, 0.8f));
                g.arc(cx, cy, r + g.px(), -sway - 1.1f, -sway + 1.1f, g.px() * 1.4f, edge(c));
            }
            case "mark" -> {
                float s = ph * 0.065f * k;
                float h = s * 1.4f;
                float y = feet - ph * 1.1f - 0.42f * ph / 1.8f * (k - 1f) - ph * 0.012f * MathHelper.sin(t * 2.4f);
                float bend = cx - s * 0.28f;
                diamondHalf(g, cx, y - h, cx - s, y, cx, y + h, bend, y, Colors.withAlpha(Colors.lerp(c, Colors.NIGHT, 0.55f), 0.6f));
                diamondHalf(g, cx, y - h, bend, y, cx, y + h, cx + s, y, c);
                g.line(cx, y - h, cx + s, y, g.px() * 1.4f, edge(c));
                g.line(cx + s, y, cx, y + h, g.px() * 1.4f, edge(c));
            }
            case "brackets" -> {
                float grow = ph * 0.03f * k + (Motion.reduced() ? 0f : ph * 0.012f * MathHelper.sin(t * 2.2f));
                float x0 = cx - ph * 0.2f - grow;
                float x1 = cx + ph * 0.2f + grow;
                float y0 = feet - ph * 1.03f - grow;
                float y1 = feet + grow * 0.4f;
                float l = ph * 0.1f * k;
                float w = g.px() * 2f;
                int col = edge(c);
                for (int i = 0; i < 4; i++) {
                    float x = (i & 1) == 0 ? x0 : x1;
                    float y = (i & 2) == 0 ? y0 : y1;
                    float sx = (i & 1) == 0 ? 1f : -1f;
                    float sy = (i & 2) == 0 ? 1f : -1f;
                    g.line(x, y, x + sx * l, y, w, col);
                    g.line(x, y, x, y + sy * l, w, col);
                }
            }
            default -> {
                float rx = ph * 0.27f * k;
                float light = t * 0.55f * MathHelper.TAU;
                g.orbit(cx, feet, rx, rx * 0.3f, 0f, g.px() * 2.4f, c, light);
                float lx = cx + MathHelper.cos(light) * rx;
                float ly = feet + MathHelper.sin(light) * rx * 0.3f;
                g.circle(lx, ly, g.px() * 2.2f, edge(c));
            }
        }
    }

    private void diamondHalf(Gfx g, float x0, float y0, float x1, float y1, float x2, float y2, float x3, float y3, int color) {
        xs[0] = x0;
        ys[0] = y0;
        xs[1] = x1;
        ys[1] = y1;
        xs[2] = x2;
        ys[2] = y2;
        xs[3] = x3;
        ys[3] = y3;
        g.polygon(xs, ys, 4, color);
    }

    /** A pseudo-random number of a particle, 0..1, the same every loop. */
    private static float noise(int i, int salt) {
        float v = MathHelper.sin(i * 12.9898f + salt * 78.233f) * 43758.547f;
        return v - (float) Math.floor(v);
    }

    /** One burst of the chosen shape that repeats; {@code unit} is one block in inspector units. */
    private void particles(Gfx g, float ox, float oy, float unit) {
        float life = Features.hitParticles.life();
        float cycle = life + 0.5f;
        float t = Motion.reduced() ? life * 0.35f : Motion.seconds() % cycle;
        int n = Math.round(Features.hitParticles.amount());
        int c = Features.hitParticles.color();
        float size = Features.hitParticles.size();
        String shape = Features.hitParticles.shape();
        for (int i = 0; i < n; i++) {
            float own = life * (0.7f + 0.45f * noise(i, 1));
            if (t > own) {
                continue;
            }
            float p = t / own;
            float u = -0.6f + 1.6f * noise(i, 2);
            float a = MathHelper.TAU * noise(i, 3);
            float speed = (1.1f + 1.5f * noise(i, 4)) * (shape.equals("bubbles") ? 0.45f : 1f);
            float vx = MathHelper.sqrt(1f - u * u) * MathHelper.cos(a) * speed;
            float vy = u * speed;
            float drag = shape.equals("sparks") ? 3.2f : 2.4f;
            float gravity = switch (shape) {
                case "sparks" -> 7f;
                case "bubbles" -> -1.4f;
                case "stars" -> 1.2f;
                default -> 4f;
            };
            float travel = (1f - (float) Math.exp(-drag * t)) / drag;
            float x = ox + vx * travel * unit;
            float y = oy - (vy * travel - 0.5f * gravity * t * t) * unit;
            float fade = Math.min(1f, p / 0.08f) * (p < 0.6f ? 1f : 1f - (p - 0.6f) / 0.4f);
            int col = Colors.withAlpha(c, fade);
            float r = size * (0.7f + 0.5f * noise(i, 5)) * 0.065f * unit;
            switch (shape) {
                case "sparks" -> {
                    float sx = vx * (float) Math.exp(-drag * t);
                    float sy = -(vy * (float) Math.exp(-drag * t) - gravity * t);
                    float len = MathHelper.sqrt(sx * sx + sy * sy) + 1e-4f;
                    float l = r * (1.4f + Math.min(2.2f, len * 0.6f));
                    g.line(x, y, x - sx / len * l, y - sy / len * l, Math.max(g.px(), r * 0.32f), col);
                }
                case "bubbles" -> {
                    float pop = p < 0.8f ? 0f : (p - 0.8f) / 0.2f;
                    float rr = r * (0.7f + 0.4f * p) * (1f + 0.9f * pop);
                    g.ring(x, y, rr, Math.max(g.px(), r * 0.2f * (1f - 0.8f * pop)), col);
                }
                case "stars" -> {
                    float rr = r * (0.9f + 0.25f * MathHelper.sin(t * 14f + i));
                    g.line(x, y - rr, x, y + rr, Math.max(g.px(), rr * 0.2f), col);
                    g.line(x - rr * 0.8f, y, x + rr * 0.8f, y, Math.max(g.px(), rr * 0.2f), col);
                }
                default -> g.crescent(x, y, r, 0.6f, MathHelper.TAU * noise(i, 6) + t * 3f, col);
            }
        }
    }

    /** A flat ring of shards around the chest, seen a little from above. */
    private void totem(Gfx g, float cx, float cy, float unit) {
        int c = Features.totem.burstColor();
        int warm = Colors.lerp(c, Colors.MOONLIGHT, 0.35f);
        float life = 1.15f;
        float t = Motion.reduced() ? 0.35f : Motion.seconds() % (life + 0.6f);
        if (t > life) {
            return;
        }
        float p = t / life;
        float fade = Math.min(1f, p / 0.08f) * (p < 0.6f ? 1f : 1f - (p - 0.6f) / 0.4f);
        float travel = (1f - (float) Math.exp(-2.1f * t)) / 2.1f;
        for (int i = 0; i < 20; i++) {
            float a = MathHelper.TAU * i / 20f;
            float speed = 2.6f + (i % 3) * 0.35f;
            float up = 0.35f + (i % 4) * 0.12f;
            float x = cx + MathHelper.cos(a) * speed * travel * unit;
            float y = cy + MathHelper.sin(a) * speed * travel * unit * 0.32f - (up * travel - 0.7f * t * t) * unit;
            int col = Colors.withAlpha(i % 2 == 0 ? c : warm, fade);
            if (i % 5 == 0) {
                float r = 0.085f * unit;
                g.line(x, y - r, x, y + r, Math.max(g.px(), r * 0.2f), col);
                g.line(x - r * 0.8f, y, x + r * 0.8f, y, Math.max(g.px(), r * 0.2f), col);
            } else {
                g.crescent(x, y, 0.075f * unit, 0.6f, a + t * 3f, col);
            }
        }
    }

    /** The speaker with two soft waves going out. */
    private void sound(Gfx g, float x, float y, float ph) {
        float s = ph * 0.12f;
        Icons.draw(g, Icon.SPEAKER, x, y, s, Colors.DUST);
        float t = Motion.reduced() ? 0.5f : Motion.seconds() % 1.2f / 1.2f;
        for (int i = 0; i < 2; i++) {
            float p = (t + i * 0.5f) % 1f;
            g.arc(x + s * 0.2f, y, s * (0.55f + 0.6f * p), -0.7f, 0.7f, g.px() * 1.4f,
                    Colors.withAlpha(ThemeAccent.current(), 1f - p));
        }
    }
}
