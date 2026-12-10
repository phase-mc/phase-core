package dev.phasecore.module;

import dev.phasecore.module.setting.BoolSetting;
import dev.phasecore.module.setting.FloatSetting;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The undo stack of the Pult: newest first, at most fifty steps, every kind of change comes back whole. */
class UndoStackTest {
    static final class TestModule extends Module {
        final BoolSetting flag = add(new BoolSetting("flag", true));
        final FloatSetting size = add(new FloatSetting("size", 1f, 0.5f, 2f, 0.1f, FloatSetting.Format.MULTIPLIER));

        TestModule(String id, boolean on) {
            super(id, ModuleCategory.INTERFACE, on);
        }
    }

    @Test
    void newestComesBackFirst() {
        UndoStack stack = new UndoStack();
        List<String> done = new ArrayList<>();
        stack.push("a", () -> done.add("a"));
        stack.push("b", () -> done.add("b"));
        assertEquals("b", stack.undo().label());
        assertEquals("a", stack.undo().label());
        assertNull(stack.undo());
        assertEquals(List.of("b", "a"), done);
        assertTrue(stack.isEmpty());
    }

    @Test
    void keepsOnlyTheLastFifty() {
        UndoStack stack = new UndoStack();
        List<Integer> done = new ArrayList<>();
        for (int i = 0; i < UndoStack.LIMIT + 10; i++) {
            int n = i;
            stack.push("step " + i, () -> done.add(n));
        }
        assertEquals(UndoStack.LIMIT, stack.size());
        while (stack.undo() != null) {
            // run them all
        }
        assertEquals(UndoStack.LIMIT, done.size());
        assertEquals(UndoStack.LIMIT + 9, done.get(0));
        assertEquals(10, done.get(done.size() - 1), "the oldest ten are gone");
    }

    @Test
    void switchesSettingsAndSnapshotsRevert() {
        TestModule m = new TestModule("fps", false);
        UndoStack stack = new UndoStack();
        stack.toggle("on", m);
        m.toggle();
        assertTrue(m.isEnabled());
        stack.setting("size", m.size);
        m.size.set(1.8f);
        stack.settings("reset", m.settings());
        m.flag.set(false);
        m.size.set(0.6f);
        stack.undo();
        assertTrue(m.flag.get());
        assertEquals(1.8f, m.size.get(), 1e-4);
        stack.undo();
        assertEquals(1f, m.size.get(), 1e-4);
        stack.undo();
        assertFalse(m.isEnabled());

        TestModule other = new TestModule("cps", true);
        stack.snapshot("preset", List.of(m, other));
        m.setEnabled(true);
        other.setEnabled(false);
        other.flag.set(false);
        stack.undo();
        assertFalse(m.isEnabled());
        assertTrue(other.isEnabled());
        assertTrue(other.flag.get());
    }

    @Test
    void undoingSavesLikeAnyChange() {
        int[] saves = {0};
        Module.setChangeListener(() -> saves[0]++);
        try {
            TestModule m = new TestModule("ping", false);
            UndoStack stack = new UndoStack();
            stack.toggle("on", m);
            m.toggle();
            int before = saves[0];
            stack.undo();
            assertTrue(saves[0] > before, "the config is told to save");
        } finally {
            Module.setChangeListener(null);
        }
    }
}
