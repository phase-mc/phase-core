package dev.phasecore.hud;

import dev.phasecore.ui.core.Motion;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NoticesTest {
    @BeforeEach
    void clear() {
        Notices.clear();
    }

    @Test
    void emptyQueueShowsNothing() {
        assertFalse(Notices.update());
        assertEquals("", Notices.text());
    }

    @Test
    void quickTogglesReplaceEachOtherAndOthersWait() {
        Notices.show(Notices.Kind.ON, "a", 1000);
        int first = Notices.serial();
        Notices.show(Notices.Kind.OFF, "b", 1000);
        assertEquals("b", Notices.text());
        assertNotEquals(first, Notices.serial());
        Notices.show(Notices.Kind.WARN, "c", 1000);
        assertTrue(Notices.update());
        assertEquals("b", Notices.text(), "a warning waits for its turn");
        Notices.clear();
        assertFalse(Notices.update());
    }

    @Test
    void theSameTextIsNotQueuedTwice() {
        Notices.show(Notices.Kind.WARN, "a", 1000);
        Notices.show(Notices.Kind.WARN, "a", 1000);
        Notices.show(Notices.Kind.INFO, "b", 1000);
        assertEquals("a", Notices.text());
    }

    @Test
    void aRepeatedAnswerWaitsInLineOnce() {
        Notices.show(Notices.Kind.BLOCKED, "join", 1000);
        for (int i = 0; i < 9; i++) {
            Notices.show(Notices.Kind.BLOCKED, "key", 1000);
        }
        assertEquals("join", Notices.text(), "repeats do not push the first notice out");
        assertEquals(List.of("join", "key"), drain());
    }

    @Test
    void eventsWithAnotherMetaAllWait() {
        Notices.show(Notices.Kind.INFO, "a", 0);
        Notices.show(Notices.Kind.TOTEM, "Totem used", "2 left", 0);
        Notices.show(Notices.Kind.TOTEM, "Totem used", "1 left", 0);
        assertEquals(List.of("a", "Totem used2 left", "Totem used1 left"), drain());
    }

    /** Everything in line, first to last. */
    private static List<String> drain() {
        List<String> all = new ArrayList<>();
        while (!Notices.text().isEmpty()) {
            all.add(Notices.text() + Notices.meta());
            Notices.dropFirst();
        }
        return all;
    }

    @Test
    void overflowDropsTheOldest() {
        for (int i = 0; i < 9; i++) {
            Notices.show(Notices.Kind.WARN, "n" + i, 1000);
        }
        assertEquals("n3", Notices.text());
    }

    @Test
    void eventsCarryTheirMetaLine() {
        Notices.show(Notices.Kind.TOTEM, "Totem used", "2 left", IslandTiming.EVENT_MS);
        assertTrue(Notices.update());
        assertEquals(Notices.Kind.TOTEM, Notices.kind());
        assertEquals("2 left", Notices.meta());
        assertEquals(IslandTiming.EVENT_MS, Notices.duration(), 1e-9);
        Notices.show(Notices.Kind.INFO, "plain", 1000);
        Notices.clear();
        assertEquals("", Notices.meta());
        assertEquals(0.0, Notices.duration(), 1e-9);
    }

    @Test
    void eventsFollowEachOtherOnRealTime() {
        Notices.show(Notices.Kind.KILL, "a", "streak 2", IslandTiming.EVENT_MS);
        Notices.show(Notices.Kind.SHOT, "b", "2026-12-04 18:40", IslandTiming.EVENT_MS);
        assertTrue(Notices.update());
        assertEquals(0.0, Notices.elapsed(), 1e-9);
        Motion.advanceForTest(1_000_000_000L);
        assertTrue(Notices.update());
        assertEquals("a", Notices.text());
        assertEquals(1000.0, Notices.elapsed(), 1e-6);
        assertEquals(1f, IslandTiming.expansion(Notices.elapsed(), Notices.duration()), 1e-6f, "open while it holds");
        Motion.advanceForTest(1_600_000_000L);
        assertTrue(Notices.update());
        assertEquals("b", Notices.text(), "after 2.5 s the next event takes the pill");
        assertEquals(Notices.Kind.SHOT, Notices.kind());
        assertEquals(0.0, Notices.elapsed(), 1e-9);
        Motion.advanceForTest(2_600_000_000L);
        assertFalse(Notices.update());
    }

    @Test
    void aQuickAnswerKeepsThePillOpen() {
        Notices.show(Notices.Kind.ON, "a", 1400);
        assertTrue(Notices.update());
        Motion.advanceForTest(1_000_000_000L);
        Notices.show(Notices.Kind.OFF, "b", 1400);
        assertTrue(Notices.update());
        assertEquals("b", Notices.text());
        assertEquals(IslandTiming.OPEN_MS, Notices.elapsed(), 1e-3);
        assertEquals(1f, IslandTiming.expansion(Notices.elapsed(), Notices.duration()), 1e-6f);
    }
}
