package dev.phasecore.visual;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The ring of trail points: fixed size, newest first, only real moves, old points run out. */
class TrailBufferTest {
    @Test
    void newestComesFirstAndTheRingNeverGrows() {
        TrailBuffer b = new TrailBuffer(4);
        for (int i = 0; i < 10; i++) {
            assertTrue(b.push(i, 0, 0, i * 10.0, 0.05));
        }
        assertEquals(4, b.size(), "the oldest points were overwritten");
        assertEquals(4, b.capacity());
        assertEquals(9.0, b.x(0));
        assertEquals(8.0, b.x(1));
        assertEquals(6.0, b.x(3), "the oldest kept point");
        assertEquals(60.0, b.time(3));
    }

    @Test
    void standingStillLeavesNoNewPoints() {
        TrailBuffer b = new TrailBuffer(8);
        assertTrue(b.push(0, 64, 0, 0, 0.07));
        assertFalse(b.push(0.03, 64, 0.03, 16, 0.07), "a shuffle in place is not a move");
        assertFalse(b.push(0, 64.02, 0, 32, 0.07));
        assertTrue(b.push(0.1, 64, 0, 48, 0.07));
        assertEquals(2, b.size());
    }

    @Test
    void oldPointsRunOutByAge() {
        TrailBuffer b = new TrailBuffer(16);
        for (int i = 0; i < 6; i++) {
            b.push(i, 0, 0, i * 100.0, 0.01);
        }
        b.prune(600.0, 250.0);
        assertEquals(2, b.size(), "points older than 250 ms are gone");
        assertEquals(5.0, b.x(0));
        assertEquals(4.0, b.x(1));
        b.prune(10_000.0, 250.0);
        assertEquals(0, b.size());
        assertTrue(b.push(3, 0, 0, 10_000.0, 0.05), "an emptied ring takes points again");
        assertEquals(1, b.size());
    }

    @Test
    void clearForgetsEverything() {
        TrailBuffer b = new TrailBuffer(3);
        b.push(1, 2, 3, 0, 0);
        b.clear();
        assertEquals(0, b.size());
        assertTrue(b.push(1, 2, 3, 0, 0.5), "after a clear the same spot counts as new");
    }
}
