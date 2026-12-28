package dev.phasecore.compat;

import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.server.level.ParticleStatus;

/**
 * The graphics mode of the game (fast, fancy, fabulous) and options whose values are numbered. This Minecraft has no
 * single mode any more: fancy is see-through leaves here, fabulous is the better transparency on top of them.
 */
public final class GraphicsOptions {
    public static final int FAST = 0;
    public static final int FANCY = 1;
    public static final int FABULOUS = 2;

    /** The values the game's own fast and fancy presets use. */
    private static final int NEAR_WEATHER = 5;
    private static final int FAR_WEATHER = 10;

    private static boolean declined;

    private GraphicsOptions() {
    }

    public static int mode(Options o) {
        if (o.improvedTransparency().get()) {
            return FABULOUS;
        }
        return o.cutoutLeaves().get() ? FANCY : FAST;
    }

    public static void setMode(Options o, int mode) {
        o.cutoutLeaves().set(mode != FAST);
        o.improvedTransparency().set(mode == FABULOUS);
    }

    public static boolean fancy(Options o) {
        return mode(o) != FAST;
    }

    public static void setFancy(Options o, boolean fancy) {
        setMode(o, fancy ? FANCY : FAST);
    }

    /** False after the player refused the mode on a graphics card the game warns about. */
    public static boolean offersFabulous(Minecraft client) {
        return !declined;
    }

    public static void declineFabulous(Minecraft client) {
        client.getGpuWarnlistManager().dismissWarning();
        declined = true;
    }

    /** 0 all, 1 decreased, 2 minimal. */
    public static int particles(Options o) {
        return o.particles().get().ordinal();
    }

    public static void setParticles(Options o, int mode) {
        o.particles().set(ParticleStatus.values()[Math.floorMod(mode, 3)]);
    }

    /** Detail of rain and snow: how far around the player it falls. */
    public static Boolean fancyWeather(Options o) {
        return o.weatherRadius().get() > NEAR_WEATHER;
    }

    /** False when there is no such option. */
    public static boolean setFancyWeather(Options o, boolean fancy) {
        o.weatherRadius().set(fancy ? FAR_WEATHER : NEAR_WEATHER);
        return true;
    }

    /** The dark edges of the picture. */
    public static Boolean vignette(Options o) {
        return o.vignette().get();
    }

    /** False when there is no such option. */
    public static boolean setVignette(Options o, boolean on) {
        o.vignette().set(on);
        return true;
    }
}
