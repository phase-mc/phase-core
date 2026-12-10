package dev.phasecore.module.preset;

import dev.phasecore.config.NamedConfig;
import dev.phasecore.module.ModuleIds;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The configs of Phase, read only: the former module presets (they switch the widgets and helpers) and the former looks
 * (they switch the visual modules and a few of their settings). Each names only its own part, so loading one leaves the
 * rest of the player's setup alone. Ids start with {@code phase-}.
 */
public final class BuiltInConfigs {
    private static final List<NamedConfig> ALL = build();

    private BuiltInConfigs() {
    }

    public static List<NamedConfig> all() {
        return ALL;
    }

    /** A copy of a built-in, so nobody changes the shared one. */
    public static java.util.Optional<NamedConfig> find(String id) {
        for (NamedConfig c : ALL) {
            if (c.id.equals(id)) {
                return java.util.Optional.of(c.copy());
            }
        }
        return java.util.Optional.empty();
    }

    private static List<NamedConfig> build() {
        List<NamedConfig> out = new ArrayList<>();
        for (ModulePreset p : PresetManager.builtIns()) {
            NamedConfig c = config(p.id(), p.nameKey());
            for (String id : ModuleIds.MODS) {
                c.modules.computeIfAbsent(id, k -> new NamedConfig.Entry()).enabled = p.stateOf(id);
            }
            out.add(c);
        }
        for (VisualStyle s : VisualStyle.ALL) {
            NamedConfig c = config(s.id(), s.nameKey());
            for (String id : ModuleIds.VISUALS) {
                c.modules.computeIfAbsent(id, k -> new NamedConfig.Entry()).enabled = s.on().contains(id);
            }
            for (Map.Entry<String, Map<String, com.google.gson.JsonElement>> e : s.values().entrySet()) {
                c.modules.computeIfAbsent(e.getKey(), k -> new NamedConfig.Entry()).settings.putAll(e.getValue());
            }
            out.add(c);
        }
        return List.copyOf(out);
    }

    private static NamedConfig config(String id, String nameKey) {
        NamedConfig c = new NamedConfig();
        c.id = NamedConfig.BUILT_IN_PREFIX + id.replace('_', '-');
        c.builtIn = true;
        c.nameKey = nameKey;
        c.name = id;
        return c;
    }
}
