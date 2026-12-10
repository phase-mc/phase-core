package dev.phasecore.module.setting;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;

public final class BoolSetting extends Setting<Boolean> {
    public BoolSetting(String id, boolean defaultValue) {
        super(id, defaultValue);
    }

    public boolean on() {
        return Boolean.TRUE.equals(value);
    }

    /** Whether the option works now: on, and not held back. */
    public boolean active() {
        return on() && blocked() == null;
    }

    public void toggle() {
        set(!on());
    }

    @Override
    protected Boolean sanitize(Boolean raw) {
        return raw;
    }

    @Override
    public JsonElement toJson() {
        return new JsonPrimitive(on());
    }

    @Override
    public void fromJson(JsonElement element) {
        if (element != null && element.isJsonPrimitive() && element.getAsJsonPrimitive().isBoolean()) {
            value = element.getAsBoolean();
        }
    }
}
