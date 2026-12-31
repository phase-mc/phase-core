package dev.phasecore.visual;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BlurRulesTest {
    /** What is left of a trail after some time, drawn in frames of equal length. */
    private static double left(int frames, float frameMs, float strength) {
        double left = 1;
        for (int i = 0; i < frames; i++) {
            left *= BlurRules.keep(frameMs, strength);
        }
        return left;
    }

    @Test
    void trailLastsEquallyLongAtAnyFrameRate() {
        double at30 = left(3, 100f / 3, 0.5f);
        assertEquals(at30, left(6, 100f / 6, 0.5f), 1e-4);
        assertEquals(at30, left(24, 100f / 24, 0.5f), 1e-4);
        assertEquals(at30, left(100, 1f, 0.5f), 1e-4);
    }

    @Test
    void strongerMeansLonger() {
        assertTrue(BlurRules.keep(16f, 1f) > BlurRules.keep(16f, 0.5f));
        assertTrue(BlurRules.keep(16f, 0.5f) > BlurRules.keep(16f, 0.1f));
        assertEquals(0f, BlurRules.keep(16f, 0f));
        assertEquals(BlurRules.keep(16f, 1f), BlurRules.keep(16f, 3f));
    }

    @Test
    void framesBeforeAPauseAreForgotten() {
        assertFalse(BlurRules.stale(0f));
        assertFalse(BlurRules.stale(200f));
        assertTrue(BlurRules.stale(251f));
        assertTrue(BlurRules.stale(-1f));
        assertTrue(BlurRules.stale(Float.NaN));
        assertEquals(0f, BlurRules.keep(400f, 1f));
    }

    /** The shader rounds the trail towards the new frame; this is the same step on one channel. */
    @Test
    void stillPictureBecomesSharp() {
        float keep = BlurRules.keep(1f, 1f);
        int history = 255;
        int frames = 0;
        while (history != 40 && frames < 1000) {
            history = 40 + (int) ((history - 40) * keep);
            frames++;
        }
        assertEquals(40, history);
        assertTrue(frames < 500, "gone within half a second at 1000 FPS: " + frames);
    }
}
