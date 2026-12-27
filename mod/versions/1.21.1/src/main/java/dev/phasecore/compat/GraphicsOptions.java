package dev.phasecore.compat;

import net.minecraft.client.GraphicsStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.ParticleStatus;

/** The graphics mode of the game (fast, fancy, fabulous) and options whose values are numbered. */
public final class GraphicsOptions {
    public static final int FAST = 0;
    public static final int FANCY = 1;
    public static final int FABULOUS = 2;

    private GraphicsOptions() {
    }

    public static int mode(Options o) {
        return o.graphicsMode().get().getId();
    }

    public static void setMode(Options o, int mode) {
        o.graphicsMode().set(GraphicsStatus.byId(mode));
    }

    public static boolean fancy(Options o) {
        return mode(o) != FAST;
    }

    public static void setFancy(Options o, boolean fancy) {
        setMode(o, fancy ? FANCY : FAST);
    }

    /** False after the player refused the mode on a graphics card the game warns about. */
    public static boolean offersFabulous(Minecraft client) {
        return !client.getGpuWarnlistManager().isSkippingFabulous();
    }

    public static void declineFabulous(Minecraft client) {
        client.getGpuWarnlistManager().dismissWarningAndSkipFabulous();
    }

    /** 0 all, 1 decreased, 2 minimal. */
    public static int particles(Options o) {
        return o.particles().get().ordinal();
    }

    public static void setParticles(Options o, int mode) {
        o.particles().set(ParticleStatus.values()[Math.floorMod(mode, 3)]);
    }

    /** Detail of rain and snow, or null: this Minecraft has no option for it. */
    public static Boolean fancyWeather(Options o) {
        return null;
    }

    /** False when there is no such option. */
    public static boolean setFancyWeather(Options o, boolean fancy) {
        return false;
    }

    /** The dark edges of the picture, or null: this Minecraft has no option for them. */
    public static Boolean vignette(Options o) {
        return null;
    }

    /** False when there is no such option. */
    public static boolean setVignette(Options o, boolean on) {
        return false;
    }
}
