package dev.phasecore.config;

import com.google.gson.JsonElement;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/** Stored state of one module: on/off and raw setting values, validated by the settings themselves. */
public final class ModuleState {
    public boolean enabled;
    public Map<String, JsonElement> settings = new LinkedHashMap<>();

    public ModuleState() {
    }

    public ModuleState(boolean enabled) {
        this.enabled = enabled;
    }

    void sanitize() {
        if (settings == null) {
            settings = new LinkedHashMap<>();
        }
        settings.values().removeIf(Objects::isNull);
    }
}
