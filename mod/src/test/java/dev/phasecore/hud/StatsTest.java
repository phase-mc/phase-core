package dev.phasecore.hud;

import dev.phasecore.ui.core.Easing;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StatsTest {
    @Test
    void clicksCountInOneSecondWindow() {
        ClickCounter c = new ClickCounter();
        for (int i = 0; i < 10; i++) {
            c.click(1000 + i * 50L);
        }
        assertEquals(10, c.cps(1500));
        assertEquals(0, c.cps(3000));
        c.reset();
        assertEquals(0, c.cps(1500));
    }

    @Test
    void onePercentLowReflectsSpikes() {
        FrameStats s = new FrameStats();
        long t = 1_000_000_000L;
        for (int i = 0; i < 300; i++) {
            t += i % 100 == 0 ? 50_000_000L : 5_000_000L; // mostly 200 FPS, a 20 FPS spike every 100 frames
            s.frame(t);
        }
        s.update(t);
        assertTrue(s.onePercentLow() < 30f, "low " + s.onePercentLow());
        assertTrue(s.averageFrameMs() > 4.5f && s.averageFrameMs() < 7f, "avg " + s.averageFrameMs());
    }

    @Test
    void houseCurveIsMonotonicAndBounded() {
        assertEquals(0f, Easing.house(0f));
        assertEquals(1f, Easing.house(1f));
        float prev = 0f;
        for (int i = 1; i <= 100; i++) {
            float v = Easing.house(i / 100f);
            assertTrue(v >= prev - 1e-4f);
            prev = v;
        }
        // fast start: past the midpoint well before half the time
        assertTrue(Easing.house(0.25f) > 0.6f);
        assertEquals(Easing.bezier(0.16f, 1f, 0.3f, 1f, 0.4f), Easing.house(0.4f), 0.01f);
    }
}
