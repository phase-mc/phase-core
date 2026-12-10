package dev.phasecore.module.setting;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;

import java.util.Arrays;
import java.util.List;

/** One of a few named options; labels come from "phase-core.choice.<option>". */
public final class ChoiceSetting extends Setting<String> {
    private final List<String> options;

    public ChoiceSetting(String id, String defaultValue, String... options) {
        super(id, defaultValue);
        this.options = List.copyOf(Arrays.asList(options));
        if (!this.options.contains(defaultValue)) {
            throw new IllegalArgumentException("Default " + defaultValue + " is not an option of " + id);
        }
    }

    public List<String> options() {
        return options;
    }

    public boolean is(String option) {
        return option.equals(value);
    }

    public static String labelKey(String option) {
        return "phase-core.choice." + option;
    }

    @Override
    protected String sanitize(String raw) {
        return raw != null && options.contains(raw) ? raw : null;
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
