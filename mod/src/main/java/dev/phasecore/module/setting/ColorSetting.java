package dev.phasecore.module.setting;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.core.ThemeAccent;

/**
 * ARGB colour picked from a fixed set of swatches, stored as "#AARRGGBB". A themed setting also offers
 * {@link #THEME}: the accent of the chosen sky theme, stored as "theme".
 */
public final class ColorSetting extends Setting<Integer> {
    /** Not a colour: "by theme". */
    public static final int THEME = 0;

    private final int[] swatches;
    private final boolean themed;

    public ColorSetting(String id, int defaultValue, int[] swatches) {
        this(id, defaultValue, swatches, false);
    }

    private ColorSetting(String id, int defaultValue, int[] swatches, boolean themed) {
        super(id, defaultValue);
        this.swatches = swatches.clone();
        this.themed = themed;
    }

    /** The accent palette with "by theme" in front. */
    public static ColorSetting themed(String id, int defaultValue) {
        return themed(id, defaultValue, Colors.ACCENTS);
    }

    /** Own swatches with "by theme" in front. */
    public static ColorSetting themed(String id, int defaultValue, int[] colors) {
        int[] swatches = new int[colors.length + 1];
        System.arraycopy(colors, 0, swatches, 1, colors.length);
        return new ColorSetting(id, defaultValue, swatches, true);
    }

    public ColorSetting(String id, int defaultValue) {
        this(id, defaultValue, Colors.ACCENTS);
    }

    public int argb() {
        return value == THEME ? ThemeAccent.current() : value;
    }

    public int[] swatches() {
        return swatches.clone();
    }

    @Override
    protected Integer sanitize(Integer raw) {
        return raw == null ? null : themed && raw == THEME ? raw : (Integer) (raw | 0xFF000000);
    }

    @Override
    public JsonElement toJson() {
        return new JsonPrimitive(value == THEME ? "theme" : Colors.toHex(value));
    }

    @Override
    public void fromJson(JsonElement element) {
        if (element != null && element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()) {
            if (themed && element.getAsString().equals("theme")) {
                value = THEME;
                return;
            }
            int parsed = Colors.parseHex(element.getAsString(), value);
            value = parsed == THEME ? THEME : parsed | 0xFF000000;
        }
    }
}
