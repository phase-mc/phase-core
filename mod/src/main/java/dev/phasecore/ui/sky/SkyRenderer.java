package dev.phasecore.ui.sky;

import dev.phasecore.compat.GameCompat;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.core.Motion;
import dev.phasecore.ui.core.ThemeAccent;
import dev.phasecore.ui.render.Gfx;
import dev.phasecore.ui.render.MoonPhase;
import net.minecraft.client.Minecraft;

import java.util.Random;

/**
 * Procedural night sky: gradient, horizon glow, a moon phase, two soft ridges and a few slow stars.
 * Everything is a handful of vertex-coloured shapes in the GUI layer: no textures, no shaders.
 */
public final class SkyRenderer {
    private static final int STARS = 150;
    private static final float[] SX = new float[STARS];
    private static final float[] SY = new float[STARS];
    private static final float[] SR = new float[STARS];
    private static final float[] SB = new float[STARS];
    private static final float[] SP = new float[STARS];
    private static final int RIDGE = 72;
    private static final float[] FAR = new float[RIDGE + 1];
    private static float parallaxX;
    private static float parallaxY;

    static {
        Random r = new Random(0x5EEDL);
        for (int i = 0; i < STARS; i++) {
            SX[i] = r.nextFloat();
            float t = r.nextFloat();
            SY[i] = t * t * 0.78f;
            float big = r.nextFloat();
            SR[i] = big > 0.96f ? 1.1f : (big > 0.8f ? 0.75f : 0.5f);
            SB[i] = 0.25f + r.nextFloat() * 0.6f;
            SP[i] = r.nextFloat() * 6.283f;
        }
        for (int i = 0; i <= RIDGE; i++) {
            float x = i / (float) RIDGE;
            FAR[i] = (float) (Math.sin(x * 5.1 + 0.7) * 0.45 + Math.sin(x * 11.7 + 2.1) * 0.25 + Math.sin(x * 23.3) * 0.1);
        }
    }

    private SkyRenderer() {
    }

    /** Full cosmic backdrop for themes without the panorama. */
    public static void render(Gfx g, SkyTheme theme, float w, float h, float mouseX, float mouseY) {
        updateParallax(w, h, mouseX, mouseY);
        g.rect(0, 0, w, h, theme.top);
        g.gradientV(0, 0, w, h * 0.5f, theme.top, theme.mid);
        g.gradientV(0, h * 0.5f, w, h * 0.3f, theme.mid, theme.horizon);
        g.gradientV(0, h * 0.8f, w, h * 0.2f + 1, theme.horizon, theme.ground);

        stars(g, theme, w, h);
        float glowY = h * 0.82f;
        g.glow(w * 0.62f + parallaxX * 0.3f, glowY, w * 0.78f, h * 0.30f, theme.glow);
        if (Colors.alpha(theme.glowWarm) > 0) {
            g.glow(w * 0.3f, h * 0.86f, w * 0.45f, h * 0.18f, theme.glowWarm);
        }
        Minecraft client = Minecraft.getInstance();
        int phase = client.level != null ? GameCompat.moonPhase(client.level) : -1;
        moon(g, theme, w * 0.86f + parallaxX * 0.15f, h * 0.19f + parallaxY * 0.15f, Math.max(10f, h * 0.05f),
                fullness(phase), phase >= 0 && MoonPhase.waning(phase));
        ridge(g, FAR, w, h, h * 0.80f, h * 0.03f, Colors.withAlpha(theme.ridgeFar, 0.55f), parallaxX * 0.45f);
        horizon(g, theme, w, h);
    }

    /** Rim colour of the horizon: the warm accent, ice for the ice theme. */
    public static int rim(SkyTheme theme) {
        return theme == SkyTheme.MOON_ICE ? Colors.ICE : ThemeAccent.current();
    }

    /**
     * The curved moon horizon at the bottom: dark surface, a thin bright limb that fades toward the
     * edges and a warm atmosphere glow above it.
     */
    private static void horizon(Gfx g, SkyTheme theme, float w, float h) {
        int rim = rim(theme);
        float top = h * 0.835f + parallaxY * 0.25f;
        float r = w * 1.5f;
        float cx = w * 0.58f + parallaxX * 0.4f;
        float cy = top + r;
        int n = 120;
        float x0 = -w * 0.04f;
        float x1 = w * 1.04f;
        float[] xs = new float[n + 1];
        float[] ys = new float[n + 1];
        float[] ks = new float[n + 1];
        for (int i = 0; i <= n; i++) {
            float x = x0 + (x1 - x0) * i / n;
            float dx = x - cx;
            xs[i] = x;
            ys[i] = cy - (float) Math.sqrt(Math.max(0f, r * r - dx * dx));
            float d = Math.abs(dx) / (w * 0.62f);
            ks[i] = (float) Math.exp(-d * d * 1.6f);
        }
        // atmosphere: a wide soft glow sitting on the limb
        g.glow(cx, top + h * 0.01f, w * 0.7f, h * 0.2f, Colors.withAlpha(rim, 0.16f));
        float band = h * 0.07f;
        int surfaceTop = Colors.lerp(theme.ground, rim, 0.16f);
        float[] ax = new float[2], ay = new float[2], bx = new float[2], by = new float[2];
        for (int i = 0; i < n; i++) {
            ax[0] = xs[i];
            ax[1] = xs[i + 1];
            bx[0] = xs[i];
            bx[1] = xs[i + 1];
            float k = (ks[i] + ks[i + 1]) / 2f;
            // haze above the limb
            ay[0] = ys[i] - band;
            ay[1] = ys[i + 1] - band;
            by[0] = ys[i];
            by[1] = ys[i + 1];
            g.strip(ax, ay, bx, by, 2, rim & 0x00FFFFFF, Colors.withAlpha(rim, 0.05f + 0.20f * k));
            // surface, lit near the limb
            ay[0] = ys[i];
            ay[1] = ys[i + 1];
            by[0] = ys[i] + h * 0.09f;
            by[1] = ys[i + 1] + h * 0.09f;
            g.strip(ax, ay, bx, by, 2, Colors.lerp(theme.ground, surfaceTop, k), theme.ground);
            ay[0] = by[0];
            ay[1] = by[1];
            by[0] = h + 1;
            by[1] = h + 1;
            g.strip(ax, ay, bx, by, 2, theme.ground, theme.ground);
        }
        // the limb: a crisp line, brightest in the middle (two feathered strips, no overlapping joints)
        float f = g.px() * 1.2f;
        int limb = Colors.lerp(rim, 0xFFFFFFFF, 0.35f);
        for (int i = 0; i < n; i++) {
            float k = (ks[i] + ks[i + 1]) / 2f;
            int c = Colors.withAlpha(limb, 0.08f + 0.62f * k);
            ax[0] = xs[i];
            ax[1] = xs[i + 1];
            bx[0] = xs[i];
            bx[1] = xs[i + 1];
            ay[0] = ys[i] - f;
            ay[1] = ys[i + 1] - f;
            by[0] = ys[i];
            by[1] = ys[i + 1];
            g.strip(ax, ay, bx, by, 2, c & 0x00FFFFFF, c);
            ay[0] = ys[i];
            ay[1] = ys[i + 1];
            by[0] = ys[i] + f;
            by[1] = ys[i + 1] + f;
            g.strip(ax, ay, bx, by, 2, c, c & 0x00FFFFFF);
        }
    }

    /** Veil with darker left and bottom zones, so white text over the art keeps its contrast. */
    public static void legibility(Gfx g, float w, float h, float strength) {
        g.gradientH(0, 0, w * 0.45f, h, Colors.withAlpha(Colors.NIGHT, 0.38f * strength), Colors.NIGHT & 0x00FFFFFF);
        g.gradientV(0, h * 0.55f, w, h * 0.45f + 1, Colors.NIGHT & 0x00FFFFFF, Colors.withAlpha(Colors.NIGHT, 0.55f * strength));
    }

    private static void updateParallax(float w, float h, float mouseX, float mouseY) {
        float tx = Motion.reduced() ? 0f : -(mouseX / Math.max(1f, w) - 0.5f) * 8f;
        float ty = Motion.reduced() ? 0f : -(mouseY / Math.max(1f, h) - 0.5f) * 4f;
        float k = 1f - (float) Math.exp(-Motion.frameSeconds() * 3.5f);
        parallaxX += (tx - parallaxX) * k;
        parallaxY += (ty - parallaxY) * k;
    }

    private static void stars(Gfx g, SkyTheme theme, float w, float h) {
        float t = Motion.seconds();
        boolean still = Motion.reduced();
        float drift = still ? 0f : (t * 0.0025f) % 1f;
        for (int i = 0; i < STARS; i++) {
            float x = ((SX[i] + drift * (0.4f + SB[i] * 0.3f)) % 1f) * w + parallaxX * (0.2f + SB[i] * 0.3f);
            float y = SY[i] * h + parallaxY * 0.3f;
            float tw = still ? 1f : 0.72f + 0.28f * (float) Math.sin(t * (0.45f + SB[i] * 0.8f) + SP[i]);
            float a = SB[i] * tw * (1f - SY[i] * 0.55f);
            float size = Math.max(g.px(), SR[i] * g.px() * 2.2f);
            int c = Colors.withAlpha(theme.star, a);
            if (SR[i] > 1f) {
                g.glow(x, y, size * 4f, size * 4f, Colors.withAlpha(theme.star, a * 0.22f));
            }
            g.rect(g.snap(x), g.snap(y), size, size, c);
        }
    }

    /**
     * Fullness of the sky's moon for a world moon phase ({@code Level.getMoonPhase()}); a negative phase means no
     * world, where the moon shows the mark's own phase like the lobby.
     */
    public static float fullness(int worldPhase) {
        return worldPhase < 0 ? MoonPhase.MARK : MoonPhase.fullness(worldPhase);
    }

    /**
     * The theme's moon: a total eclipse (dark disc, bright ring) or the moon in phase {@code f} drawn by
     * {@link Gfx#moonPhase}. The settings draw their theme previews with it, so they show what the sky shows.
     */
    public static void moon(Gfx g, SkyTheme theme, float cx, float cy, float r, float f, boolean waning) {
        moon(g, theme, cx, cy, r, f, waning, true);
    }

    /** The same; {@code halo} off leaves out the wide outer glow, for small previews that must stay in their card. */
    public static void moon(Gfx g, SkyTheme theme, float cx, float cy, float r, float f, boolean waning, boolean halo) {
        if (theme.eclipse) {
            if (halo) {
                g.glow(cx, cy, r * 4.2f, r * 4.2f, Colors.withAlpha(theme.moon, 0.10f));
            }
            g.glow(cx, cy, r * 1.9f, r * 1.9f, Colors.withAlpha(theme.moon, 0.32f));
            g.ring(cx, cy, r + g.px() * 1.5f, g.px() * 2f, Colors.withAlpha(theme.moon, 0.85f));
            g.circle(cx, cy, r, 0xFF060607);
            return;
        }
        if (halo) {
            g.glow(cx, cy, r * 5f, r * 5f, Colors.withAlpha(theme.moon, 0.08f));
        }
        g.glow(cx, cy, r * 2.2f, r * 2.2f, Colors.withAlpha(theme.moon, 0.14f));
        g.moonPhase(cx, cy, r, f, waning, theme.moon, Colors.withAlpha(Colors.lerp(theme.top, theme.moon, 0.10f), 0.9f));
    }

    private static void ridge(Gfx g, float[] shape, float w, float h, float base, float amp, int color, float shift) {
        float[] tx = new float[RIDGE + 1];
        float[] ty = new float[RIDGE + 1];
        float[] bx = new float[RIDGE + 1];
        float[] by = new float[RIDGE + 1];
        float span = w + 24f;
        for (int i = 0; i <= RIDGE; i++) {
            float x = -12f + span * i / RIDGE + shift;
            tx[i] = x;
            ty[i] = base - shape[i] * amp;
            bx[i] = x;
            by[i] = h + 1;
        }
        g.strip(tx, ty, bx, by, RIDGE + 1, color, color);
        // soft rim light on the crest
        float[] rx = new float[RIDGE + 1];
        float[] ry = new float[RIDGE + 1];
        for (int i = 0; i <= RIDGE; i++) {
            rx[i] = tx[i];
            ry[i] = ty[i] - g.px() * 1.5f;
        }
        g.strip(rx, ry, tx, ty, RIDGE + 1, 0x00FFFFFF, Colors.withAlpha(Colors.BONE, 0.05f));
    }
}
