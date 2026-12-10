package dev.phasecore.hud;

import dev.phasecore.ui.core.Easing;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The Island opens with ease-out cubic, holds, and folds back within the event's 2.5 s. */
class IslandTimingTest {
    private static final double D = IslandTiming.EVENT_MS;

    @Test
    void anEventLastsAboutTwoAndAHalfSeconds() {
        assertEquals(2500.0, D, 1e-9);
        assertEquals(0f, IslandTiming.expansion(-1, D));
        assertEquals(0f, IslandTiming.expansion(0, D));
        assertEquals(0f, IslandTiming.expansion(D, D));
        assertEquals(0f, IslandTiming.expansion(D + 100, D));
        assertEquals(0f, IslandTiming.expansion(10, 0));
    }

    @Test
    void itOpensWithEaseOutCubic() {
        float open = IslandTiming.OPEN_MS;
        for (float p : new float[]{0.1f, 0.25f, 0.5f, 0.75f, 0.9f}) {
            assertEquals(Easing.outCubic(p), IslandTiming.expansion(open * p, D), 1e-5f, "p " + p);
        }
        // ease-out: most of the way in the first half
        assertTrue(IslandTiming.expansion(open * 0.5f, D) > 0.85f);
        assertEquals(1f, IslandTiming.expansion(open, D), 1e-6f);
    }

    @Test
    void itHoldsThenFoldsBack() {
        float close = IslandTiming.CLOSE_MS;
        assertEquals(1f, IslandTiming.expansion(D / 2, D));
        assertEquals(1f, IslandTiming.expansion(D - close - 1, D));
        float prev = 1f;
        for (double t = D - close; t < D; t += 20) {
            float e = IslandTiming.expansion(t, D);
            assertTrue(e <= prev + 1e-6f, "folding never grows back at " + t);
            prev = e;
        }
        double p = 0.5;
        assertEquals(1f - Easing.outCubic((float) p), IslandTiming.expansion(D - close * (1 - p), D), 1e-5f);
        assertTrue(IslandTiming.expansion(D - 5, D) < 0.05f);
    }

    @Test
    void shortNoticesShareTheirTimeBetweenOpeningAndFolding() {
        double d = 400;
        assertTrue(IslandTiming.expansion(100, d) > 0.5f);
        assertEquals(1f, IslandTiming.expansion(200, d), 1e-5f);
        assertTrue(IslandTiming.expansion(399, d) < 0.05f);
    }

    @Test
    void textShowsOnlyWhenTheCapsuleIsMostlyOpen() {
        assertEquals(0f, IslandTiming.content(0f));
        assertEquals(0f, IslandTiming.content(IslandTiming.CONTENT_FROM));
        assertEquals(1f, IslandTiming.content(1f), 1e-6f);
        assertEquals(0.5f, IslandTiming.content((1f + IslandTiming.CONTENT_FROM) / 2f), 1e-5f);
    }

    @Test
    void widthRunsFromTheRestingPillToTheFullOne() {
        assertEquals(17f, IslandTiming.width(17f, 120f, 0f), 1e-6f);
        assertEquals(120f, IslandTiming.width(17f, 120f, 1f), 1e-6f);
        assertEquals(68.5f, IslandTiming.width(17f, 120f, 0.5f), 1e-5f);
        assertEquals(120f, IslandTiming.width(17f, 120f, 3f), 1e-6f);
    }

    @Test
    void aReplacedNoticeKeepsTheCapsuleOpen() {
        assertEquals(-1.0, IslandTiming.keepOpen(-1), 1e-9);
        assertEquals(100.0, IslandTiming.keepOpen(100), 1e-9);
        assertEquals(IslandTiming.OPEN_MS, IslandTiming.keepOpen(2000), 1e-6);
        assertEquals(1f, IslandTiming.expansion(IslandTiming.keepOpen(2000), D), 1e-6f);
    }
}
