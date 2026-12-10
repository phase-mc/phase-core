package dev.phasecore.module.setting;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;

import java.util.Locale;

/** Slider value, clamped to [min, max] and snapped to the step. */
public final class FloatSetting extends Setting<Float> {
    public enum Format { PERCENT, MULTIPLIER, INTEGER, NUMBER, SIGNED, DEGREES, TIME_OF_DAY }

    private final float min;
    private final float max;
    private final float step;
    private final Format format;

    public FloatSetting(String id, float defaultValue, float min, float max, float step, Format format) {
        super(id, defaultValue);
        this.min = min;
        this.max = max;
        this.step = step;
        this.format = format;
        this.value = sanitize(defaultValue);
    }

    public float min() {
        return min;
    }

    public float max() {
        return max;
    }

    public float step() {
        return step;
    }

    public float value() {
        return value;
    }

    /** Position of the value on the slider track, 0..1. */
    public float fraction() {
        return max > min ? (value - min) / (max - min) : 0f;
    }

    public void setFraction(float t) {
        set(min + Math.max(0f, Math.min(1f, t)) * (max - min));
    }

    @Override
    protected Float sanitize(Float raw) {
        if (raw == null || raw.isNaN() || raw.isInfinite()) {
            return null;
        }
        float v = Math.max(min, Math.min(max, raw));
        if (step > 0f) {
            v = min + Math.round((v - min) / step) * step;
            v = Math.max(min, Math.min(max, v));
            v = Math.round(v * 10000f) / 10000f;
        }
        return v;
    }

    /** Short label for the value next to the slider. */
    public String display() {
        float v = value;
        return switch (format) {
            case PERCENT -> Math.round(v * 100f) + "%";
            case MULTIPLIER -> (Math.abs(v - Math.round(v)) < 0.05f
                    ? Integer.toString(Math.round(v))
                    : String.format(Locale.ROOT, "%.1f", v)) + "×";
            case INTEGER -> Integer.toString(Math.round(v));
            case NUMBER -> number(v);
            case SIGNED -> Math.abs(v) < 0.005f ? "0" : (v > 0 ? "+" : "−") + number(Math.abs(v));
            case DEGREES -> (v < -0.5f ? "−" : "") + Math.abs(Math.round(v)) + "°";
            case TIME_OF_DAY -> timeOfDay(Math.round(v));
        };
    }

    /** Up to two digits after the point, no trailing zeros. */
    private static String number(float v) {
        String s = String.format(Locale.ROOT, "%.2f", v);
        return s.replaceAll("0+$", "").replaceAll("\\.$", "");
    }

    /** Minecraft ticks to a 24-hour clock: tick 0 is 06:00. */
    public static String timeOfDay(int ticks) {
        int t = Math.floorMod(ticks + 6000, 24000);
        int hours = t / 1000;
        int minutes = (t % 1000) * 60 / 1000;
        return String.format(Locale.ROOT, "%02d:%02d", hours, minutes);
    }

    @Override
    public JsonElement toJson() {
        return new JsonPrimitive(value);
    }

    @Override
    public void fromJson(JsonElement element) {
        if (element != null && element.isJsonPrimitive() && element.getAsJsonPrimitive().isNumber()) {
            Float clean = sanitize(element.getAsFloat());
            if (clean != null) {
                value = clean;
            }
        }
    }
}
