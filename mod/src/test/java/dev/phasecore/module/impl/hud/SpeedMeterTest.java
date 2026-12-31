package dev.phasecore.module.impl.hud;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SpeedMeterTest {
    @Test
    void sprintingAlongTheGround() {
        SpeedMeter m = new SpeedMeter();
        for (int t = 0; t < 40; t++) {
            m.at(t, t * 0.28, 64 + t * 0.1, 0);
        }
        assertEquals(5.6, m.speed(false), 1e-9);
        assertEquals(Math.hypot(5.6, 2), m.speed(true), 1e-9);
    }

    /** The widget is asked once a frame, so at a low frame rate ticks are skipped. */
    @Test
    void skippedTicksDoNotRaiseIt() {
        SpeedMeter m = new SpeedMeter();
        for (int t = 0; t < 40; t += 3) {
            m.at(t, t * 0.28, 64, 0);
        }
        assertEquals(5.6, m.speed(false), 1e-9);
    }

    @Test
    void aTeleportIsNotASpeed() {
        SpeedMeter m = new SpeedMeter();
        m.at(1, 0, 64, 0);
        m.at(2, 5000, 64, 0);
        assertEquals(0, m.speed(false));
        m.at(3, 5000.2, 64, 0);
        assertEquals(4, m.speed(false), 1e-6);
    }

    @Test
    void theClockCountsHours() {
        assertEquals("0:00", ClockModule.span(59));
        assertEquals("0:07", ClockModule.span(7 * 60));
        assertEquals("12:30", ClockModule.span(12 * 3600 + 30 * 60 + 5));
    }
}
