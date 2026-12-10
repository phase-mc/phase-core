package dev.phasecore.module;

import dev.phasecore.module.setting.BoolSetting;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ModuleManagerTest {
    static final class TestModule extends Module {
        final BoolSetting option = add(new BoolSetting("option", true));
        int enables;
        int disables;

        TestModule(String id, ModuleCategory category, boolean on) {
            super(id, category, on);
        }

        @Override
        protected void onEnable() {
            enables++;
        }

        @Override
        protected void onDisable() {
            disables++;
        }
    }

    private ModuleManager manager() {
        ModuleManager m = new ModuleManager();
        m.register(new TestModule("fps", ModuleCategory.INTERFACE, true));
        m.register(new TestModule("zoom", ModuleCategory.UTILITIES, false));
        m.register(new TestModule("hit_color", ModuleCategory.COMBAT, false));
        return m;
    }

    @Test
    void duplicateIdsAreRejected() {
        ModuleManager m = manager();
        assertThrows(IllegalArgumentException.class, () -> m.register(new TestModule("fps", ModuleCategory.INTERFACE, true)));
    }

    @Test
    void categoriesAndCounts() {
        ModuleManager m = manager();
        assertEquals(1, m.byCategory(ModuleCategory.INTERFACE).size());
        assertEquals(1, m.enabledCount(ModuleCategory.INTERFACE));
        assertEquals(0, m.enabledCount(ModuleCategory.UTILITIES));
    }

    @Test
    void toggleCallsHooksOnlyOnChange() {
        TestModule t = new TestModule("x", ModuleCategory.SYSTEM, false);
        t.setEnabled(false);
        assertEquals(0, t.disables);
        t.toggle();
        t.toggle();
        assertEquals(1, t.enables);
        assertEquals(1, t.disables);
    }

    @Test
    void statesRoundTrip() {
        ModuleManager m = manager();
        Map<String, Boolean> states = m.states();
        m.applyStates(Map.of("fps", false, "zoom", true, "unknown", true));
        assertFalse(m.find("fps").orElseThrow().isEnabled());
        assertTrue(m.find("zoom").orElseThrow().isEnabled());
        m.applyStates(states);
        assertEquals(states, m.states());
    }

    @Test
    void searchMatchesTextIdAndFilter() {
        ModuleManager m = manager();
        List<Module> byName = m.search("приближ", null, mod -> mod.id().equals("zoom") ? "Зум приближение" : "");
        assertEquals(List.of("zoom"), byName.stream().map(Module::id).toList());
        assertEquals(1, m.search("hit", null, mod -> "").size());
        assertEquals(0, m.search("hit", ModuleCategory.INTERFACE, mod -> "").size());
        assertEquals(3, m.search("  ", null, mod -> "").size());
    }

    @Test
    void toggleKeysToggleBoundModules() {
        ModuleManager m = manager();
        Module zoom = m.find("zoom").orElseThrow();
        zoom.toggleKey().set(71);
        List<Module> toggled = m.handleToggleKey(71);
        assertEquals(1, toggled.size());
        assertTrue(zoom.isEnabled());
        assertTrue(m.handleToggleKey(72).isEmpty());
    }

    @Test
    void changeListenerFiresOnStateAndSettingChanges() {
        int[] calls = {0};
        Module.setChangeListener(() -> calls[0]++);
        try {
            TestModule t = new TestModule("y", ModuleCategory.SYSTEM, false);
            t.toggle();
            t.option.toggle();
            assertEquals(2, calls[0]);
        } finally {
            Module.setChangeListener(null);
        }
    }
}
