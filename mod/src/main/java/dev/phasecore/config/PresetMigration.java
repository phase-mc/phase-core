package dev.phasecore.config;

import dev.phasecore.module.preset.ModulePreset;
import dev.phasecore.module.preset.PresetManager;

import java.io.IOException;
import java.util.List;
import java.util.function.IntFunction;

/**
 * Schema 10: the presets the player saved in config.json become files of {@code configs/}, once. A preset only switched
 * modules, so its config names the switches and nothing else. Free of game classes.
 */
public final class PresetMigration {
    private PresetMigration() {
    }

    /** Russian or English name of a moved preset; the game's translations are not loaded yet when this runs. */
    public static String name(String language, int number) {
        return ("en".equals(language) ? "Custom " : "Свой ") + number;
    }

    /**
     * Writes one config per stored preset and returns how many there were. An IO error stops the move, so the presets
     * stay in config.json and the move runs again next time; a config that is already there is not written twice.
     */
    public static int run(List<PresetData> stored, ConfigStore store, IntFunction<String> name, long now) throws IOException {
        List<ModulePreset> presets = PresetManager.legacy(stored);
        List<NamedConfig> existing = presets.isEmpty() ? List.of() : store.list();
        for (ModulePreset p : presets) {
            NamedConfig c = new NamedConfig();
            c.name = name.apply(p.number());
            p.states().forEach((id, on) -> c.modules.computeIfAbsent(id, k -> new NamedConfig.Entry()).enabled = on);
            if (existing.stream().noneMatch(e -> same(e, c))) {
                store.saveAs(c, now);
            }
        }
        return presets.size();
    }

    private static boolean same(NamedConfig a, NamedConfig b) {
        if (!a.name.equals(b.name) || a.modules.size() != b.modules.size()) {
            return false;
        }
        for (var e : b.modules.entrySet()) {
            NamedConfig.Entry other = a.modules.get(e.getKey());
            if (other == null || !java.util.Objects.equals(other.enabled, e.getValue().enabled)) {
                return false;
            }
        }
        return true;
    }
}
