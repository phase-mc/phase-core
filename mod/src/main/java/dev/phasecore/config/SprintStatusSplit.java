package dev.phasecore.config;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * Schema 7: the sprint status on the HUD was a switch of "toggle_sprint" ("show_status" with its plate settings);
 * now it is the module "sprint_status". The player sees the same HUD as before: the status is on when Toggle Sprint
 * was on and showed it, and keeps its plate, opacity and accent. Presets get the status where they had Toggle Sprint.
 */
final class SprintStatusSplit {
    private static final String SOURCE = "toggle_sprint";
    private static final String TARGET = "sprint_status";
    private static final String SWITCH = "show_status";
    private static final String[] STYLE = {"background", "opacity", "accent"};

    private SprintStatusSplit() {
    }

    static void apply(JsonObject modules, JsonElement presets) {
        if (modules.get(SOURCE) instanceof JsonObject sprint) {
            split(modules, sprint);
        }
        if (presets != null && presets.isJsonArray()) {
            for (JsonElement preset : presets.getAsJsonArray()) {
                if (preset.isJsonObject() && preset.getAsJsonObject().get("modules") instanceof JsonObject states
                        && states.has(SOURCE) && !states.has(TARGET)) {
                    states.addProperty(TARGET, bool(states.get(SOURCE), false));
                }
            }
        }
    }

    private static void split(JsonObject modules, JsonObject sprint) {
        JsonObject from = sprint.get("settings") instanceof JsonObject o ? o : new JsonObject();
        boolean shown = bool(from.remove(SWITCH), true);
        JsonObject moved = new JsonObject();
        for (String key : STYLE) {
            JsonElement value = from.remove(key);
            if (value != null) {
                moved.add(key, value);
            }
        }
        if (modules.has(TARGET)) {
            return;
        }
        JsonObject status = new JsonObject();
        status.addProperty("enabled", bool(sprint.get("enabled"), false) && shown);
        status.add("settings", moved);
        modules.add(TARGET, status);
    }

    private static boolean bool(JsonElement e, boolean fallback) {
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isBoolean() ? e.getAsBoolean() : fallback;
    }
}
