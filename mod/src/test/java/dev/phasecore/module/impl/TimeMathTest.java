package dev.phasecore.module.impl;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Time of the atmosphere: a fixed hour, the day at another pace, or the local clock; the server's day always stays. */
class TimeMathTest {
    private static final long DAY = TimeMath.DAY;
    private static final long HOUR_MS = 3_600_000L;

    @Test
    void aFixedHourKeepsTheServersDay() {
        assertEquals(DAY * 5 + 18000L, TimeMath.fixed(DAY * 5 + 1234L, 18000L));
        assertEquals(DAY * 5 + 6000L, TimeMath.fixed(DAY * 5 + 23999L, 30000L), "hours wrap inside the day");
        assertEquals(DAY * 2 + 100L, TimeMath.keepDay(DAY * 2 + 50L, -23900L));
    }

    @Test
    void speedRunsFromItsAnchor() {
        assertEquals(1000.0, TimeMath.speed(1000.0, 0.0, 0.0, 4f), 1e-9);
        assertEquals(1020.0, TimeMath.speed(1000.0, 0.0, 1000.0, 1f), 1e-9, "speed 1: twenty ticks a second, the game's pace");
        assertEquals(1080.0, TimeMath.speed(1000.0, 0.0, 1000.0, 4f), 1e-9);
        assertEquals(1000.0, TimeMath.speed(1000.0, 0.0, 60_000.0, 0f), 1e-9, "speed 0 stands still");
        assertEquals(1000.0, TimeMath.speed(1000.0, 500.0, 100.0, 4f), 1e-9, "a clock going back changes nothing");
    }

    @Test
    void realTimeFollowsTheLocalClock() {
        assertEquals(18000L, TimeMath.real(0L, 0), "midnight");
        assertEquals(0L, TimeMath.real(6 * HOUR_MS, 0), "06:00 is the game's sunrise");
        assertEquals(6000L, TimeMath.real(12 * HOUR_MS, 0), "noon");
        assertEquals(12000L, TimeMath.real(18 * HOUR_MS, 0));
        assertEquals(6000L, TimeMath.real(9 * HOUR_MS, (int) (3 * HOUR_MS)), "09:00 UTC is noon three hours east");
        assertEquals(6000L, TimeMath.real(15 * HOUR_MS, (int) (-3 * HOUR_MS)));
        assertEquals(6500L, TimeMath.real(12 * HOUR_MS + 30 * 60_000L, 0), "half an hour is 500 ticks");
    }

    @Test
    void theAtmosphereUsesTheChosenClock() {
        SimpleModules.Atmosphere a = new SimpleModules.Atmosphere();
        long server = DAY * 7 + 3000L;
        a.time.set("server");
        assertEquals(server, a.timeOfDay(server, 0.0, 0L, 0));
        a.time.set("night");
        assertEquals(DAY * 7 + 18000L, a.timeOfDay(server, 0.0, 0L, 0));
        a.time.set("real");
        assertEquals(DAY * 7 + 6000L, a.timeOfDay(server, 0.0, 12 * HOUR_MS, 0));
        a.time.set("speed");
        a.speed.set(2f);
        assertEquals(DAY * 7 + 3000L, a.timeOfDay(server, 10_000.0, 0L, 0), "the running day starts at the server's hour");
        assertEquals(DAY * 7 + 3040L, a.timeOfDay(server, 11_000.0, 0L, 0), "twice the pace: 40 ticks a second");
        assertEquals(DAY * 7 + 3000L + 40L * 30, a.timeOfDay(server, 40_000.0, 0L, 0));
    }
}
