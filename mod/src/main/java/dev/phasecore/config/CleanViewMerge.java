package dev.phasecore.config;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * Schema 4: the old "no_hurt_cam" and "low_fire" modules are switches of "clean_view". The player sees the
 * same picture as before: what was on stays on, and parts of clean view that were not used stay off.
 */
final class CleanViewMerge {
    private static final String TARGET = "clean_view";
    private static final String TILT = "no_hurt_cam";
    private static final String FIRE = "low_fire";
    private static final String KEY = "toggle_key";

    private CleanViewMerge() {
    }

    static void apply(JsonObject modules, JsonElement presets) {
        if (modules.has(TILT) || modules.has(FIRE)) {
            mergeModules(modules);
        }
        if (presets != null && presets.isJsonArray()) {
            for (JsonElement preset : presets.getAsJsonArray()) {
                if (preset.isJsonObject() && preset.getAsJsonObject().get("modules") instanceof JsonObject states) {
                    mergeStates(states);
                }
            }
        }
    }

    private static void mergeModules(JsonObject modules) {
        JsonObject tilt = object(modules.remove(TILT));
        JsonObject fire = object(modules.remove(FIRE));
        JsonObject clean = object(modules.get(TARGET));
        JsonObject settings = object(clean.get("settings"));
        boolean cleanOn = bool(clean.get("enabled"), false);
        boolean tiltOn = bool(tilt.get("enabled"), false);
        boolean fireOn = bool(fire.get("enabled"), false);
        if (cleanOn || tiltOn || fireOn) {
            settings.addProperty("hide_hurt_tilt", tiltOn);
            settings.addProperty("low_fire", fireOn);
            for (String own : new String[]{"hide_vignette", "hide_safe_fire"}) {
                settings.addProperty(own, cleanOn && bool(settings.get(own), true));
            }
        }
        JsonElement offset = object(fire.get("settings")).get("fire_offset");
        if (offset != null) {
            settings.add("fire_offset", offset);
        }
        for (JsonObject old : new JsonObject[]{tilt, fire}) {
            JsonElement key = object(old.get("settings")).get(KEY);
            if (key != null && !settings.has(KEY)) {
                settings.add(KEY, key);
            }
        }
        clean.addProperty("enabled", cleanOn || tiltOn || fireOn);
        clean.add("settings", settings);
        modules.add(TARGET, clean);
    }

    private static void mergeStates(JsonObject states) {
        if (!states.has(TILT) && !states.has(FIRE)) {
            return;
        }
        boolean on = bool(states.remove(TILT), false) | bool(states.remove(FIRE), false) | bool(states.get(TARGET), false);
        states.addProperty(TARGET, on);
    }

    private static JsonObject object(JsonElement e) {
        return e instanceof JsonObject o ? o : new JsonObject();
    }

    private static boolean bool(JsonElement e, boolean fallback) {
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isBoolean() ? e.getAsBoolean() : fallback;
    }
}
