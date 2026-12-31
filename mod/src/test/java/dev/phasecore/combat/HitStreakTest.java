package dev.phasecore.combat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class HitStreakTest {
    @Test
    void hitsAddUpUntilOneIsTaken() {
        HitStreak s = new HitStreak();
        assertEquals(0, s.hits(0));
        s.hit(2.9, 100);
        s.hit(2.5, 700);
        assertEquals(2, s.hits(800));
        assertEquals(2.5, s.reach(800));
        s.taken();
        assertEquals(0, s.hits(900));
        assertEquals(2.5, s.reach(900), "the reach of the last hit stays readable");
        s.hit(3, 1000);
        assertEquals(1, s.hits(1000));
    }

    @Test
    void aPauseEndsTheRow() {
        HitStreak s = new HitStreak();
        s.hit(2, 0);
        s.hit(2, 500);
        assertEquals(2, s.hits(500 + HitStreak.KEEP_MS));
        assertEquals(0, s.hits(501 + HitStreak.KEEP_MS));
        assertEquals(-1, s.reach(501 + HitStreak.REACH_MS));
        s.hit(2, 10_000);
        assertEquals(1, s.hits(10_000));
    }

    @Test
    void anotherWorldStartsOver() {
        HitStreak s = new HitStreak();
        s.hit(2, 0);
        s.clear();
        assertEquals(0, s.hits(1));
        assertEquals(-1, s.reach(1));
    }
}
