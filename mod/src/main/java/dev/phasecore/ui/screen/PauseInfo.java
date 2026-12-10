package dev.phasecore.ui.screen;

import dev.phasecore.ui.render.MoonPhase;

/**
 * What the pause sheet says about the world, as pure rules: the day, the clock, the moon and whether the place
 * of the player may be shown.
 */
public final class PauseInfo {
    private static final long DAY_TICKS = 24_000L;

    private PauseInfo() {
    }

    /** Day number as the launcher counts it: the first day is day 1. */
    public static long day(long timeOfDay) {
        return Math.floorDiv(timeOfDay, DAY_TICKS) + 1;
    }

    /** Clock time of a world time; tick 0 is 06:00. */
    public static String clock(long timeOfDay) {
        long t = Math.floorMod(timeOfDay + 6_000L, DAY_TICKS);
        long hours = t / 1_000L;
        long minutes = (t % 1_000L) * 60L / 1_000L;
        return (hours < 10 ? "0" : "") + hours + ":" + (minutes < 10 ? "0" : "") + minutes;
    }

    /**
     * Moon phase of the overworld for a world time, as {@code World.getMoonPhase()} counts it: 0 full, 1–3
     * waning, 4 new, 5–7 waxing. Used where the dimension itself has no moon (fixed time).
     */
    public static int moonPhase(long timeOfDay) {
        return (int) Math.floorMod(Math.floorDiv(timeOfDay, DAY_TICKS), 8L);
    }

    /** Lit share of the disc for the mark (0 new, 1 full), the same mapping as {@link MoonPhase#fullness}. */
    public static float fullness(int worldPhase) {
        return MoonPhase.fullness(worldPhase);
    }

    /** Light on the left while the moon wanes. */
    public static boolean waning(int worldPhase) {
        return MoonPhase.waning(worldPhase);
    }

    /** Translation key of the phase name. */
    public static String moonKey(int worldPhase) {
        return "phase-core.moon." + Math.floorMod(worldPhase, 8);
    }

    /**
     * Coordinates and the biome are shown only when the game shows them on its own debug screen: never with
     * reduced debug info (the option or the server's game rule), never while streamer mode hides the place.
     */
    public static boolean showCoordinates(boolean reducedDebugInfo, boolean streamerHides) {
        return !reducedDebugInfo && !streamerHides;
    }

    /** A coordinate with a true minus sign. */
    public static String coordinate(double value) {
        long v = (long) Math.floor(value);
        return v < 0 ? "−" + (-v) : Long.toString(v);
    }
}
