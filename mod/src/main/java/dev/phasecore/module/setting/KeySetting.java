package dev.phasecore.module.setting;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;
import dev.phasecore.compat.Keys;

/** The key that toggles a module, written to files by its name (see {@link Keys}); {@link #NONE} means unbound. */
public final class KeySetting extends Setting<Integer> {
    public static final int NONE = Keys.NONE;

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
        return raw == null ? null : Integer.valueOf(Keys.valid(raw));
    }

    @Override
    public JsonElement toJson() {
        return new JsonPrimitive(Keys.name(value));
    }

    /** Up to 0.5 the file held the number of the key. */
    @Override
    public void fromJson(JsonElement element) {
        if (element == null || !element.isJsonPrimitive()) {
            return;
        }
        JsonPrimitive p = element.getAsJsonPrimitive();
        if (p.isNumber()) {
            value = Keys.valid(p.getAsInt());
        } else if (p.isString()) {
            value = Keys.code(p.getAsString());
        }
    }
}
