package dev.phasecore.module;

import dev.phasecore.config.PresetData;
import dev.phasecore.module.preset.ModulePreset;
import dev.phasecore.module.preset.PresetManager;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PresetManagerTest {
    private static Map<String, Boolean> statesOf(ModulePreset preset) {
        return PresetManager.statesFor(preset, ModuleIds.MODS);
    }

    @Test
    void builtInsNameEveryModuleOfTheModsSpace() {
        assertEquals(List.of(PresetManager.PVP, PresetManager.SURVIVAL, PresetManager.MINIMAL),
                PresetManager.builtIns().stream().map(ModulePreset::id).toList());
        for (ModulePreset p : PresetManager.builtIns()) {
            assertEquals(ModuleIds.MODS, List.copyOf(p.states().keySet()));
            assertTrue(p.stateOf(ModuleIds.FPS), p.id() + " keeps FPS on");
            // these change what others see of the game or what is heard: only by the player's own hand
            assertFalse(p.stateOf(ModuleIds.STREAMER));
            assertFalse(p.stateOf(ModuleIds.SOUNDS));
            assertFalse(p.stateOf(ModuleIds.LOCK_SLOT));
        }
    }

    @Test
    void aPresetMatchesItsOwnStatesOnly() {
        ModulePreset pvp = PresetManager.builtIns().getFirst();
        Map<String, Boolean> states = statesOf(pvp);
        assertTrue(PresetManager.matches(pvp, states));
        // the look is not part of a preset
        for (String id : ModuleIds.VISUALS) {
            states.put(id, true);
        }
        assertTrue(PresetManager.matches(pvp, states));
        states.put(ModuleIds.FULLBRIGHT, true);
        assertFalse(PresetManager.matches(pvp, states));
    }

    @Test
    void legacyPresetsAreReadCleanly() {
        PresetData good = new PresetData();
        good.id = "custom-1";
        good.modules = new HashMap<>(Map.of(ModuleIds.CPS, true, "not_a_module", true));
        PresetData bad = new PresetData();
        bad.id = "../evil";
        PresetData dup = new PresetData();
        dup.id = "custom-1";
        dup.modules = Map.of();
        PresetData third = new PresetData();
        third.id = "custom-3";
        third.modules = Map.of(ModuleIds.ZOOM, true);
        PresetData beyond = new PresetData();
        beyond.id = "custom-9";
        beyond.modules = Map.of();
        List<ModulePreset> read = PresetManager.legacy(java.util.Arrays.asList(third, good, bad, dup, null, beyond));
        assertEquals(List.of("custom-1", "custom-3"), read.stream().map(ModulePreset::id).toList());
        assertTrue(read.get(0).stateOf(ModuleIds.CPS));
        assertFalse(read.get(0).states().containsKey("not_a_module"));
        assertEquals(3, read.get(1).number());
        assertTrue(PresetManager.legacy(null).isEmpty());
    }
}
