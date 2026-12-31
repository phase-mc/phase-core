package dev.phasecore.chat;

import dev.phasecore.module.impl.ChatModule;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RepeatsTest {
    @Test
    void onlyTheSameTextRepeats() {
        assertTrue(Repeats.same("<Alex> hi", "<Alex> hi"));
        assertFalse(Repeats.same("<Alex> hi", "<Alex> hi!"));
        assertFalse(Repeats.same("", ""), "servers clear the chat with blank messages");
        assertFalse(Repeats.same("  ", "  "));
    }

    /** Lines come newest first, and the first one ends its message. */
    @Test
    void theNewestMessageOwnsItsLines() {
        assertEquals(1, Repeats.newestLines(List.of(true, true), b -> b));
        assertEquals(3, Repeats.newestLines(List.of(true, false, false, true, false), b -> b));
        assertEquals(2, Repeats.newestLines(List.of(true, false), b -> b));
        assertEquals(0, Repeats.newestLines(List.<Boolean>of(), b -> b));
        assertEquals(0, Repeats.newestLines(List.of(false, true), b -> b), "a cut message is left alone");
    }

    @Test
    void theClockIsOfThisComputer() {
        long at = Instant.parse("2026-12-31T05:07:09Z").toEpochMilli();
        assertEquals("05:07", ChatModule.clock(at, false, ZoneId.of("UTC")));
        assertEquals("10:07:09", ChatModule.clock(at, true, ZoneId.of("UTC+5")));
    }
}
