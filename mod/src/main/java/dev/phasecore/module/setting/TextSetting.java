package dev.phasecore.module.setting;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;

import java.util.function.Predicate;

/** A short text, such as the file name of a sound; empty means "none". Values the rule refuses are never stored. */
public final class TextSetting extends Setting<String> {
    private final int max;
    private final Predicate<String> rule;

    public TextSetting(String id, String defaultValue, int max, Predicate<String> rule) {
        super(id, defaultValue);
        this.max = max;
        this.rule = rule;
    }

    /** A text is the player's own (a file name): configs neither carry nor set it. */
    @Override
    public boolean personal() {
        return true;
    }

    @Override
    protected String sanitize(String raw) {
        if (raw == null) {
            return null;
        }
        return raw.isEmpty() || raw.length() <= max && rule.test(raw) ? raw : null;
    }

    @Override
    public JsonElement toJson() {
        return new JsonPrimitive(value);
    }

    @Override
    public void fromJson(JsonElement element) {
        if (element != null && element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()) {
            String clean = sanitize(element.getAsString());
            if (clean != null) {
                value = clean;
            }
        }
    }
}
