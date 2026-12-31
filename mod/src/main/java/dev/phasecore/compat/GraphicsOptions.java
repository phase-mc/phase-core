package dev.phasecore.compat;

//? if <1.21.11
import net.minecraft.client.GraphicsStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
//? if >=1.21.4 {
/*import net.minecraft.server.level.ParticleStatus;
*///?} else
import net.minecraft.client.ParticleStatus;

/**
 * The graphics mode of the game (fast, fancy, fabulous) and options whose values are numbered. Since 1.21.11 there is no
 * single mode any more: fancy is see-through leaves there, fabulous is the better transparency on top of them.
 */
public final class GraphicsOptions {
    public static final int FAST = 0;
    public static final int FANCY = 1;
    public static final int FABULOUS = 2;

    //? if >=1.21.11 {
    /*/^* The values the game's own fast and fancy presets use. ^/
    private static final int NEAR_WEATHER = 5;
    private static final int FAR_WEATHER = 10;

    private static boolean declined;
    *///?}

    private GraphicsOptions() {
    }

    public static int mode(Options o) {
        //? if >=1.21.11 {
        /*return o.improvedTransparency().get() ? FABULOUS : o.cutoutLeaves().get() ? FANCY : FAST;
        *///?} else
        return o.graphicsMode().get().getId();
    }

    public static void setMode(Options o, int mode) {
        //? if >=1.21.11 {
        /*o.cutoutLeaves().set(mode != FAST);
        o.improvedTransparency().set(mode == FABULOUS);
        *///?} else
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
        //? if >=1.21.11 {
        /*return !declined;
        *///?} else
        return !client.getGpuWarnlistManager().isSkippingFabulous();
    }

    public static void declineFabulous(Minecraft client) {
        //? if >=1.21.11 {
        /*client.getGpuWarnlistManager().dismissWarning();
        declined = true;
        *///?} else
        client.getGpuWarnlistManager().dismissWarningAndSkipFabulous();
    }

    /** 0 all, 1 decreased, 2 minimal. */
    public static int particles(Options o) {
        return o.particles().get().ordinal();
    }

    public static void setParticles(Options o, int mode) {
        o.particles().set(ParticleStatus.values()[Math.floorMod(mode, 3)]);
    }

    /** Detail of rain and snow: how far around the player it falls; null when there is no such option. */
    public static Boolean fancyWeather(Options o) {
        //? if >=1.21.11 {
        /*return o.weatherRadius().get() > NEAR_WEATHER;
        *///?} else
        return null;
    }

    /** False when there is no such option. */
    public static boolean setFancyWeather(Options o, boolean fancy) {
        //? if >=1.21.11 {
        /*o.weatherRadius().set(fancy ? FAR_WEATHER : NEAR_WEATHER);
        return true;
        *///?} else
        return false;
    }

    /** The dark edges of the picture; null when there is no such option. */
    public static Boolean vignette(Options o) {
        //? if >=1.21.11 {
        /*return o.vignette().get();
        *///?} else
        return null;
    }

    /** False when there is no such option. */
    public static boolean setVignette(Options o, boolean on) {
        //? if >=1.21.11 {
        /*o.vignette().set(on);
        return true;
        *///?} else
        return false;
    }
}
