package dev.phasecore.config;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.util.Map;
import java.util.Set;

/**
 * Schema 8: colours that settings stored from the v0.3 palette (blue brand, violet, slate text) become their Regolith
 * counterparts. The old brand blue and violet become "theme", so every colour that carried the client's own colour
 * follows the accent theme now; so do the two effects whose default used to be the sun (hit colour, saturation).
 * Colours the player picked from the Regolith swatches stay as they are.
 */
final class PaletteMigration {
    /** Old palette value → new value ("theme" or "#AARRGGBB"). */
    static final Map<String, String> OLD = Map.of(
            "#FF2F5BFF", "theme",
            "#FF3D66FF", "theme",
            "#FF2850E6", "theme",
            "#FFA78BFA", "theme",
            "#FFC9D6FF", "#FFEDE9E1",
            "#FFF8FAFC", "#FFEDE9E1",
            "#FF38BDF8", "#FF9AD1FF",
            "#FF10B981", "#FF5FD39A",
            "#FFF59E0B", "#FFF2B65A",
            "#FFEF4444", "#FFFF6B5E");
    /** Settings whose default was the sun before they followed the theme. */
    static final Set<String> FORMERLY_SUN = Set.of("hit_color", "saturation_color");
    private static final String SUN = "#FFF2B65A";

    private PaletteMigration() {
    }

    static void apply(JsonObject modules) {
        for (Map.Entry<String, JsonElement> module : modules.entrySet()) {
            if (!(module.getValue() instanceof JsonObject state) || !(state.get("settings") instanceof JsonObject settings)) {
                continue;
            }
            for (Map.Entry<String, JsonElement> setting : settings.entrySet()) {
                String next = map(setting.getKey(), setting.getValue());
                if (next != null) {
                    setting.setValue(new JsonPrimitive(next));
                }
            }
        }
    }

    /** The new value of one stored setting, or null when it stays. */
    static String map(String id, JsonElement value) {
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) {
            return null;
        }
        String hex = value.getAsString().trim().toUpperCase(java.util.Locale.ROOT);
        String mapped = OLD.get(hex);
        if (mapped != null) {
            return mapped;
        }
        return FORMERLY_SUN.contains(id) && hex.equals(SUN) ? "theme" : null;
    }
}
