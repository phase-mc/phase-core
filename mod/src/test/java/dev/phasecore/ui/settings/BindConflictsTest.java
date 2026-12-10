package dev.phasecore.ui.settings;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BindConflictsTest {
    record Bind(String action, String key) {
    }

    @Test
    void sameKeyTwiceIsAConflict() {
        List<Bind> binds = List.of(
                new Bind("forward", "key.keyboard.w"),
                new Bind("zoom", "key.keyboard.c"),
                new Bind("emote", "key.keyboard.c"),
                new Bind("attack", "key.mouse.left"));
        BindConflicts c = BindConflicts.of(binds, Bind::key);
        assertTrue(c.conflict("key.keyboard.c"));
        assertFalse(c.conflict("key.keyboard.w"));
        assertTrue(c.used("key.keyboard.w"));
        assertFalse(c.used("key.keyboard.x"));
        assertEquals(List.of("key.keyboard.c"), c.conflictKeys());
        assertEquals(1, c.conflictCount());
        List<Bind> onC = c.on("key.keyboard.c");
        assertEquals(List.of("zoom", "emote"), onC.stream().map(Bind::action).toList());
    }

    @Test
    void unboundBindingsNeverConflict() {
        List<Bind> binds = List.of(
                new Bind("a", BindConflicts.UNBOUND),
                new Bind("b", BindConflicts.UNBOUND),
                new Bind("c", null),
                new Bind("d", ""));
        BindConflicts c = BindConflicts.of(binds, Bind::key);
        assertEquals(0, c.conflictCount());
        assertFalse(c.used(BindConflicts.UNBOUND));
    }

    @Test
    void mouseAndKeyboardAreSeparateKeys() {
        List<Bind> binds = List.of(new Bind("use", "key.mouse.right"), new Bind("pick", "key.mouse.middle"),
                new Bind("x", "key.keyboard.right"));
        assertEquals(0, BindConflicts.of(binds, Bind::key).conflictCount());
    }

    @Test
    void threeOnOneKeyCountAsOneConflict() {
        List<Bind> binds = List.of(new Bind("a", "key.keyboard.f"), new Bind("b", "key.keyboard.f"),
                new Bind("c", "key.keyboard.f"), new Bind("d", "key.keyboard.g"), new Bind("e", "key.keyboard.g"));
        BindConflicts c = BindConflicts.of(binds, Bind::key);
        assertEquals(List.of("key.keyboard.f", "key.keyboard.g"), c.conflictKeys());
        assertEquals(3, c.on("key.keyboard.f").size());
    }
}
