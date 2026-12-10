package dev.phasecore.module.setting;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;

/** GLFW key code that toggles a module; {@link #NONE} means unbound. */
public final class KeySetting extends Setting<Integer> {
    public static final int NONE = -1;
    private static final int MAX_KEY = 348; // GLFW_KEY_LAST

    public KeySetting(String id, int defaultValue) {
        super(id, defaultValue);
    }

    public int key() {
        return value;
    }

    public boolean bound() {
        return value != NONE;
    }

    /** Key bindings belong to the player's keyboard: configs neither carry nor set them. */
    @Override
    public boolean personal() {
        return true;
    }

    @Override
    protected Integer sanitize(Integer raw) {
        if (raw == null) {
            return null;
        }
        return raw >= 32 && raw <= MAX_KEY ? raw : NONE;
    }

    @Override
    public JsonElement toJson() {
        return new JsonPrimitive(value);
    }

    @Override
    public void fromJson(JsonElement element) {
        if (element != null && element.isJsonPrimitive() && element.getAsJsonPrimitive().isNumber()) {
            Integer clean = sanitize(element.getAsInt());
            if (clean != null) {
                value = clean;
            }
        }
    }
}
