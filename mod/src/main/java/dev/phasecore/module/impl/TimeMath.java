package dev.phasecore.module.impl;

/**
 * Time of day of the atmosphere, in ticks of the game (0 is 06:00, a day is 24000). The server's day count always
 * stays, so the moon phase is the server's; only the hour inside the day changes. Free of game classes.
 */
public final class TimeMath {
    public static final long DAY = 24000L;
    /** Milliseconds of a real day for one tick of the game's day. */
    private static final double REAL_MS_PER_TICK = 86_400_000.0 / DAY;
    /** A tick of the game lasts this long at speed 1. */
    private static final double MS_PER_TICK = 50.0;

    private TimeMath() {
    }

    /** The server's day with the given hour inside it. */
    public static long keepDay(long serverTime, long ticks) {
        return Math.floorDiv(serverTime, DAY) * DAY + Math.floorMod(ticks, DAY);
    }

    /** A fixed hour. */
    public static long fixed(long serverTime, long ticks) {
        return keepDay(serverTime, ticks);
    }

    /**
     * Time that runs {@code speed} times as fast as the game's from {@code anchorTicks} at {@code anchorMillis}
     * (0 stands still, 1 is the normal pace).
     */
    public static double speed(double anchorTicks, double anchorMillis, double nowMillis, float speed) {
        return anchorTicks + Math.max(0.0, nowMillis - anchorMillis) / MS_PER_TICK * Math.max(0f, speed);
    }

    /** The local clock as ticks of the game: midnight is 18000, noon 6000. */
    public static long real(long epochMillis, int zoneOffsetMillis) {
        long local = Math.floorMod(epochMillis + zoneOffsetMillis, 86_400_000L);
        return Math.floorMod((long) Math.floor(local / REAL_MS_PER_TICK) - 6000L, DAY);
    }
}
