package dev.phasecore.visual;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Rings of the jumps: at most sixteen, about 0.6 s each, growing with ease-out cubic and fading out. */
class CirclePoolTest {
    @Test
    void neverMoreThanSixteenAndTheOldestGivesWay() {
        CirclePool pool = new CirclePool();
        for (int i = 0; i < 40; i++) {
            pool.spawn(i, 64, 0, i);
        }
        assertEquals(16, CirclePool.MAX);
        assertEquals(16, pool.live(40), "the pool is full, not larger");
        boolean firstGone = true;
        for (int i = 0; i < CirclePool.MAX; i++) {
            if (pool.x(i) < 24) {
                firstGone = false;
            }
        }
        assertTrue(firstGone, "the newest sixteen rings are the ones kept");
    }

    @Test
    void aRingLivesAboutSixTenthsOfASecond() {
        CirclePool pool = new CirclePool();
        int slot = pool.spawn(0, 0, 0, 1000);
        assertTrue(pool.alive(slot, 1000));
        assertTrue(pool.alive(slot, 1599));
        assertFalse(pool.alive(slot, 1600));
        assertEquals(0.5f, pool.progress(slot, 1300), 1e-6f);
        assertEquals(0, pool.live(5000));
        assertEquals(slot, pool.spawn(1, 1, 1, 5000), "a dead slot is used again");
    }

    @Test
    void growsWithEaseOutCubicAndFades() {
        assertEquals(0f, CirclePool.grow(0f));
        assertEquals(1f, CirclePool.grow(1f));
        assertEquals(0.875f, CirclePool.grow(0.5f), 1e-6f, "1 − (1 − p)³");
        assertTrue(CirclePool.grow(0.25f) > 0.25f, "fast start, soft landing");
        assertEquals(1f, CirclePool.fade(0f));
        assertEquals(0f, CirclePool.fade(1f));
        float last = 2f;
        for (int i = 0; i <= 10; i++) {
            float f = CirclePool.fade(i / 10f);
            assertTrue(f <= last, "the ring only fades");
            last = f;
        }
    }
}
