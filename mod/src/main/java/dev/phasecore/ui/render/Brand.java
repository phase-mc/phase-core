package dev.phasecore.ui.render;

import dev.phasecore.compat.GameCompat;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.render.FontTiers.Family;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;

/**
 * The Phase mark: a moon disc cut by the terminator. In a world it shows the real phase of the world's moon,
 * outside a world a waxing gibbous moon ({@link MoonPhase#MARK}).
 */
public final class Brand {
    /** Radius of the mark at size 1: r 11.5 on a 26 px grid of the launcher, in UI units. */
    private static final float RADIUS = 5.75f;
    /** Gap between the mark and the word mark at size 1. */
    private static final float GAP = 6f;

    private Brand() {
    }

    public static void emblem(Gfx g, float cx, float cy, float r) {
        g.moonPhase(cx, cy, r, fullness(), waning(), Colors.BONE, Colors.MARK_DARK);
    }

    /** Lit share of the mark: the world's moon, or {@link MoonPhase#MARK} outside a world. */
    public static float fullness() {
        ClientLevel world = Minecraft.getInstance().level;
        return world == null ? MoonPhase.MARK : MoonPhase.fullness(GameCompat.moonPhase(world));
    }

    /** True while the world's moon wanes (lit from the left). */
    public static boolean waning() {
        ClientLevel world = Minecraft.getInstance().level;
        return world != null && MoonPhase.waning(GameCompat.moonPhase(world));
    }

    /** Mark plus the PHASE CORE word mark, vertically centred on {@code cy}; returns the total width. */
    public static float lockup(Gfx g, float x, float cy, float size) {
        float r = RADIUS * size;
        emblem(g, x + r, cy, r);
        float tx = x + r * 2 + GAP * size;
        float w = Txt.wordmark(g, tx, cy - Txt.height(g, size, Family.DISPLAY) / 2f, size);
        return tx + w - x;
    }

    public static float lockupWidth(Gfx g, float size) {
        return RADIUS * size * 2 + GAP * size + Txt.wordmarkWidth(g, size);
    }
}
