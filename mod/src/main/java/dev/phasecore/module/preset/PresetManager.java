package dev.phasecore.module.preset;

import dev.phasecore.config.PresetData;
import dev.phasecore.module.ModuleIds;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Built-in presets (PvP, survival, minimal): they switch the widgets and helpers of {@link ModuleIds#MODS} only; the
 * look belongs to {@link VisualStyle}. Both are offered as built-in configs (see {@link BuiltInConfigs}); the presets
 * the player saved before configs existed are read once for the move into config files.
 */
public final class PresetManager {
    public static final int MAX_CUSTOM = 5;
    public static final String PVP = "pvp";
    public static final String SURVIVAL = "survival";
    public static final String MINIMAL = "minimal";

    private static final List<ModulePreset> BUILT_IN = List.of(
            builtIn(PVP, Set.of(ModuleIds.FPS, ModuleIds.CPS, ModuleIds.KEYSTROKES, ModuleIds.PING, ModuleIds.ARMOR,
                    ModuleIds.POTIONS, ModuleIds.COOLDOWNS, ModuleIds.ITEM_COUNTER, ModuleIds.SATURATION,
                    ModuleIds.SPRINT_STATUS, ModuleIds.TOGGLE_SPRINT, ModuleIds.ZOOM, ModuleIds.CONTAINER_PREVIEW,
                    ModuleIds.QUIET_BACKGROUND, ModuleIds.SEARCH, ModuleIds.CHAT)),
            builtIn(SURVIVAL, Set.of(ModuleIds.FPS, ModuleIds.COORDINATES, ModuleIds.ARMOR, ModuleIds.POTIONS,
                    ModuleIds.SATURATION, ModuleIds.SPRINT_STATUS, ModuleIds.TOGGLE_SPRINT, ModuleIds.ZOOM, ModuleIds.FREELOOK, ModuleIds.CONTAINER_PREVIEW,
                    ModuleIds.SCREENSHOTS, ModuleIds.QUIET_BACKGROUND, ModuleIds.SEARCH, ModuleIds.CHAT)),
            builtIn(MINIMAL, Set.of(ModuleIds.FPS, ModuleIds.ZOOM, ModuleIds.CONTAINER_PREVIEW, ModuleIds.QUIET_BACKGROUND,
                    ModuleIds.FAST_SCREENS, ModuleIds.SEARCH, ModuleIds.CHAT)));

    private PresetManager() {
    }

    private static ModulePreset builtIn(String id, Set<String> on) {
        Map<String, Boolean> states = new LinkedHashMap<>();
        for (String moduleId : ModuleIds.MODS) {
            states.put(moduleId, on.contains(moduleId));
        }
        return new ModulePreset(id, true, 0, states);
    }

    public static List<ModulePreset> builtIns() {
        return BUILT_IN;
    }

    /** True when every preset module in {@code states} has the value the preset gives it. */
    public static boolean matches(ModulePreset preset, Map<String, Boolean> states) {
        for (Map.Entry<String, Boolean> entry : states.entrySet()) {
            if (!ModuleIds.MODS.contains(entry.getKey())) {
                continue;
            }
            if (preset.stateOf(entry.getKey()) != Boolean.TRUE.equals(entry.getValue())) {
                return false;
            }
        }
        return true;
    }

    /** States to apply for a preset: every known module gets an explicit value. */
    public static Map<String, Boolean> statesFor(ModulePreset preset, Iterable<String> moduleIds) {
        Map<String, Boolean> result = new LinkedHashMap<>();
        for (String id : moduleIds) {
            result.put(id, preset.stateOf(id));
        }
        return result;
    }

    /**
     * The presets the player saved in config.json up to schema 9 ("custom-1" to "custom-5"), cleaned: broken entries,
     * repeats and unknown modules are dropped. They become config files once (see PresetMigration).
     */
    public static List<ModulePreset> legacy(List<PresetData> stored) {
        List<ModulePreset> out = new ArrayList<>();
        if (stored == null) {
            return out;
        }
        for (PresetData data : stored) {
            if (data == null || data.id == null || !data.id.matches("custom-[1-9]") || data.modules == null) {
                continue;
            }
            int number = data.id.charAt(data.id.length() - 1) - '0';
            if (number > MAX_CUSTOM || out.stream().anyMatch(p -> p.id().equals(data.id))) {
                continue;
            }
            out.add(new ModulePreset(data.id, false, number, onlyKnown(data.modules)));
        }
        out.sort((a, b) -> Integer.compare(a.number(), b.number()));
        return out;
    }

    private static Map<String, Boolean> onlyKnown(Map<String, Boolean> states) {
        Map<String, Boolean> clean = new LinkedHashMap<>();
        for (String id : ModuleIds.MODS) {
            Boolean v = states.get(id);
            clean.put(id, Boolean.TRUE.equals(v));
        }
        return clean;
    }
}
