package dev.phasecore.module.preset;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;
import dev.phasecore.module.Module;
import dev.phasecore.module.ModuleIds;
import dev.phasecore.module.ModuleManager;
import dev.phasecore.module.setting.Setting;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A ready look: which modules of the look ({@code ModuleIds.VISUALS}) are on and a handful of their settings.
 * Never touches the preset modules. Settings it does not name keep the player's values.
 */
public record VisualStyle(String id, Set<String> on, Map<String, Map<String, JsonElement>> values) {
    public static final List<VisualStyle> ALL = List.of(
            style("eclipse", Set.of(ModuleIds.CROSSHAIR, ModuleIds.TARGET_HUD, ModuleIds.HIT_EFFECTS, ModuleIds.HIT_COLOR,
                            ModuleIds.VIEW_MODEL, ModuleIds.CLEAN_VIEW, ModuleIds.BLOCK_OVERLAY, ModuleIds.NAMETAGS,
                            ModuleIds.PHASE_ISLAND, ModuleIds.GLASS_HUD, ModuleIds.SMOOTH_UI))
                    .with(ModuleIds.CROSSHAIR, "crosshair_shape", "dot").with(ModuleIds.CROSSHAIR, "crosshair_color", "#FFEDE9E1")
                    .with(ModuleIds.HIT_EFFECTS, "hit_fx_color", "#FFEDE9E1").with(ModuleIds.HIT_EFFECTS, "hit_fx_burst", "ring")
                    .with(ModuleIds.HIT_COLOR, "hit_color", "#FFEDE9E1").with(ModuleIds.HIT_COLOR, "hit_strength", 0.4f)
                    .with(ModuleIds.BLOCK_OVERLAY, "outline_color", "#FFEDE9E1").with(ModuleIds.BLOCK_OVERLAY, "outline_fill", false)
                    .with(ModuleIds.PHASE_ISLAND, "island_idle", "off")
                    .with(ModuleIds.GLASS_HUD, "glass_opacity", 0.75f),
            style("full_moon", Set.copyOf(ModuleIds.VISUALS))
                    .with(ModuleIds.CROSSHAIR, "crosshair_shape", "ring").with(ModuleIds.CROSSHAIR, "crosshair_color", "theme")
                    .with(ModuleIds.HIT_EFFECTS, "hit_fx_color", "theme").with(ModuleIds.HIT_EFFECTS, "hit_fx_burst", "moon")
                    .with(ModuleIds.HIT_COLOR, "hit_color", "#FFF6E7C9").with(ModuleIds.HIT_COLOR, "hit_strength", 0.4f)
                    .with(ModuleIds.BLOCK_OVERLAY, "outline_color", "theme").with(ModuleIds.BLOCK_OVERLAY, "outline_fill", true)
                    .with(ModuleIds.TIME_CHANGER, "time", "night").with(ModuleIds.TIME_CHANGER, "weather", "clear")
                    .with(ModuleIds.PHASE_ISLAND, "island_idle", "world")
                    .with(ModuleIds.GLASS_HUD, "glass_opacity", 0.55f),
            style("arena", Set.of(ModuleIds.CROSSHAIR, ModuleIds.TARGET_HUD, ModuleIds.HIT_EFFECTS, ModuleIds.HIT_COLOR,
                            ModuleIds.VIEW_MODEL, ModuleIds.CLEAN_VIEW, ModuleIds.TIME_CHANGER, ModuleIds.NAMETAGS,
                            ModuleIds.PHASE_ISLAND, ModuleIds.GLASS_HUD))
                    .with(ModuleIds.CROSSHAIR, "crosshair_shape", "cross").with(ModuleIds.CROSSHAIR, "crosshair_color", "#FFEDE9E1")
                    .with(ModuleIds.CROSSHAIR, "crosshair_target", true)
                    .with(ModuleIds.HIT_EFFECTS, "hit_fx_color", "#FFEDE9E1").with(ModuleIds.HIT_EFFECTS, "hit_fx_mark", true)
                    .with(ModuleIds.HIT_EFFECTS, "hit_fx_burst", "off")
                    .with(ModuleIds.HIT_COLOR, "hit_color", "theme").with(ModuleIds.HIT_COLOR, "hit_strength", 0.5f)
                    .with(ModuleIds.CLEAN_VIEW, "hide_hurt_tilt", true).with(ModuleIds.CLEAN_VIEW, "low_fire", true)
                    .with(ModuleIds.CLEAN_VIEW, "hide_vignette", true)
                    .with(ModuleIds.TIME_CHANGER, "time", "day").with(ModuleIds.TIME_CHANGER, "weather", "clear")
                    .with(ModuleIds.PHASE_ISLAND, "island_idle", "off")
                    .with(ModuleIds.GLASS_HUD, "glass_opacity", 0.4f),
            style("vanilla", Set.of()));

    private static VisualStyle style(String id, Set<String> on) {
        return new VisualStyle(id, on, new LinkedHashMap<>());
    }

    private VisualStyle with(String module, String setting, Object value) {
        values.computeIfAbsent(module, k -> new LinkedHashMap<>()).put(setting, value instanceof Boolean b ? new JsonPrimitive(b)
                : value instanceof Number n ? new JsonPrimitive(n) : new JsonPrimitive(value.toString()));
        return this;
    }

    public String nameKey() {
        return "phase-core.style." + id;
    }

    public void apply(ModuleManager modules) {
        values.forEach((module, settings) -> modules.find(module).ifPresent(m -> settings.forEach((id, value) -> put(m, id, value))));
        for (String id : ModuleIds.VISUALS) {
            modules.setEnabled(id, on.contains(id));
        }
        Module.changed();
    }

    /** True when the visual modules look exactly like this style now. */
    public boolean matches(ModuleManager modules) {
        for (String id : ModuleIds.VISUALS) {
            Module m = modules.find(id).orElse(null);
            if (m != null && m.isEnabled() != on.contains(id)) {
                return false;
            }
        }
        for (Map.Entry<String, Map<String, JsonElement>> e : values.entrySet()) {
            Module m = modules.find(e.getKey()).orElse(null);
            if (m == null) {
                continue;
            }
            for (Setting<?> s : m.settings()) {
                JsonElement wanted = e.getValue().get(s.id());
                if (wanted != null && !same(wanted, s.toJson())) {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean same(JsonElement a, JsonElement b) {
        if (a instanceof JsonPrimitive x && b instanceof JsonPrimitive y && x.isNumber() && y.isNumber()) {
            return Math.abs(x.getAsFloat() - y.getAsFloat()) < 1e-3f;
        }
        return a.equals(b);
    }

    private static void put(Module module, String id, JsonElement value) {
        for (Setting<?> s : module.settings()) {
            if (s.id().equals(id)) {
                s.load(value);
            }
        }
    }

    /** States and settings of every visual module, to bring the player's own look back after trying a style. */
    public static final class Snapshot {
        private final Map<String, Boolean> states = new LinkedHashMap<>();
        private final Map<String, Map<String, JsonElement>> settings = new LinkedHashMap<>();

        public Snapshot(ModuleManager modules) {
            for (String id : ModuleIds.VISUALS) {
                modules.find(id).ifPresent(m -> {
                    states.put(id, m.isEnabled());
                    Map<String, JsonElement> values = new LinkedHashMap<>();
                    m.settings().forEach(s -> values.put(s.id(), s.toJson()));
                    settings.put(id, values);
                });
            }
        }

        public void restore(ModuleManager modules) {
            settings.forEach((id, values) -> modules.find(id).ifPresent(m -> values.forEach((s, v) -> put(m, s, v))));
            modules.applyStates(states);
            Module.changed();
        }
    }
}
