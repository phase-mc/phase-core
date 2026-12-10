package dev.phasecore.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import dev.phasecore.hud.HudLook;
import dev.phasecore.ui.core.ThemeAccent;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * One named config, the form of {@code configs/<id>.json}: which modules are on, their settings, HUD positions, the
 * accent and the HUD style. Anything a config does not name is left as it is when it is loaded. Free of game classes.
 */
public final class NamedConfig {
    public static final String KIND = "phase-config";
    public static final int SCHEMA = 1;
    public static final int MAX_NAME = 40;
    /** Ids of the built-in configs; no file of the player gets one. */
    public static final String BUILT_IN_PREFIX = "phase-";
    /** Bounds that keep a hand-made file from growing the config without end. */
    static final int MAX_MODULES = 256;
    static final int MAX_SETTINGS = 128;
    /** HUD offsets beyond this are no position on any screen. */
    static final int MAX_OFFSET = 4096;

    private static final Pattern MODULE_ID = Pattern.compile("[a-z0-9_]{1,40}");
    private static final Gson PRETTY = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final Gson COMPACT = new GsonBuilder().disableHtmlEscaping().create();

    /** File name without ".json"; empty for a config that has no file yet. */
    public String id = "";
    public boolean builtIn;
    /** Translation key of a built-in's name; null for the player's own configs. */
    public String nameKey;
    public String name = "";
    public long createdAt;
    public long updatedAt;
    /** Accent id, or null when the config leaves the accent alone. */
    public String accent;
    /** HUD style id, or null when the config leaves it alone. */
    public String hudStyle;
    public final Map<String, Entry> modules = new LinkedHashMap<>();

    /** One module of a config. */
    public static final class Entry {
        /** Null leaves the switch alone. */
        public Boolean enabled;
        public final Map<String, JsonElement> settings = new LinkedHashMap<>();
        /** Only for modules with a HUD widget; null leaves the widget where it is. */
        public Hud hud;
    }

    /** A widget position: offsets from one of nine anchors of the screen, and the scale. */
    public record Hud(int x, int y, float scale, String anchor) {
        static final String[] ANCHORS = {"top_left", "top_center", "top_right", "center_left", "center", "center_right",
                "bottom_left", "bottom_center", "bottom_right"};

        public static Hud of(HudPosition p) {
            int col = third(p.ax);
            int row = third(p.ay);
            return new Hud(p.ox, p.oy, HudPosition.clampScale(p.scale), ANCHORS[row * 3 + col]);
        }

        public HudPosition position() {
            int i = index(anchor);
            return new HudPosition((i % 3) / 2f, (i / 3) / 2f, clampOffset(x), clampOffset(y), scale);
        }

        static int index(String anchor) {
            for (int i = 0; i < ANCHORS.length; i++) {
                if (ANCHORS[i].equals(anchor)) {
                    return i;
                }
            }
            return -1;
        }

        private static int third(float a) {
            return Float.isNaN(a) || a < 0.25f ? 0 : a > 0.75f ? 2 : 1;
        }

        /** The same place on screen, after clamping. */
        boolean same(Hud other) {
            return other != null && anchor.equals(other.anchor) && clampOffset(x) == clampOffset(other.x)
                    && clampOffset(y) == clampOffset(other.y)
                    && Math.abs(HudPosition.clampScale(scale) - HudPosition.clampScale(other.scale)) < 1e-3f;
        }
    }

    static int clampOffset(int v) {
        return Math.max(-MAX_OFFSET, Math.min(MAX_OFFSET, v));
    }

    /** Whether a name may be written: 1 to 40 characters after trimming, none of them a control character. */
    public static boolean validName(String name) {
        if (name == null) {
            return false;
        }
        String t = name.strip();
        int n = t.codePointCount(0, t.length());
        return n >= 1 && n <= MAX_NAME && t.codePoints().noneMatch(NamedConfig::control);
    }

    /** A name read from a file: control characters dropped, trimmed, cut to 40 characters; may come out empty. */
    public static String cleanName(String raw) {
        if (raw == null) {
            return "";
        }
        StringBuilder b = new StringBuilder();
        raw.codePoints().filter(c -> !control(c)).forEach(b::appendCodePoint);
        String t = b.toString().strip();
        if (t.codePointCount(0, t.length()) > MAX_NAME) {
            t = t.substring(0, t.offsetByCodePoints(0, MAX_NAME)).strip();
        }
        return t;
    }

    private static boolean control(int c) {
        int type = Character.getType(c);
        return Character.isISOControl(c) || type == Character.FORMAT || type == Character.LINE_SEPARATOR
                || type == Character.PARAGRAPH_SEPARATOR;
    }

    /** Number of modules this config switches on. */
    public int enabledModules() {
        int n = 0;
        for (Entry e : modules.values()) {
            if (Boolean.TRUE.equals(e.enabled)) {
                n++;
            }
        }
        return n;
    }

    // ---- JSON --------------------------------------------------------------------------------------

    /**
     * Reads a config; null when the text is no object or its {@code kind} is not {@value #KIND}. Everything else is
     * lenient: unknown keys and broken values are dropped, the name is cleaned (empty when there is none).
     */
    public static NamedConfig parse(String json) {
        JsonObject o;
        try {
            JsonElement root = JsonParser.parseString(json);
            if (!root.isJsonObject()) {
                return null;
            }
            o = root.getAsJsonObject();
        } catch (JsonParseException | IllegalStateException | StackOverflowError e) {
            return null;
        }
        if (!KIND.equals(string(o, "kind"))) {
            return null;
        }
        NamedConfig c = new NamedConfig();
        c.name = cleanName(string(o, "name"));
        c.createdAt = time(o.get("createdAt"));
        c.updatedAt = time(o.get("updatedAt"));
        String accent = string(o, "accent");
        c.accent = ThemeAccent.known(accent) ? accent : null;
        String style = string(o, "hudStyle");
        c.hudStyle = HudLook.known(style) ? style : null;
        if (o.get("modules") instanceof JsonObject mods) {
            for (Map.Entry<String, JsonElement> m : mods.entrySet()) {
                if (c.modules.size() >= MAX_MODULES) {
                    break;
                }
                if (MODULE_ID.matcher(m.getKey()).matches() && m.getValue() instanceof JsonObject value) {
                    c.modules.put(m.getKey(), entry(value));
                }
            }
        }
        return c;
    }

    private static Entry entry(JsonObject o) {
        Entry e = new Entry();
        if (o.get("enabled") instanceof JsonPrimitive p && p.isBoolean()) {
            e.enabled = p.getAsBoolean();
        }
        if (o.get("settings") instanceof JsonObject settings) {
            for (Map.Entry<String, JsonElement> s : settings.entrySet()) {
                if (e.settings.size() >= MAX_SETTINGS) {
                    break;
                }
                if (MODULE_ID.matcher(s.getKey()).matches() && s.getValue() instanceof JsonPrimitive value) {
                    e.settings.put(s.getKey(), value);
                }
            }
        }
        if (o.get("hud") instanceof JsonObject hud && Hud.index(string(hud, "anchor")) >= 0
                && hud.get("x") instanceof JsonPrimitive x && x.isNumber()
                && hud.get("y") instanceof JsonPrimitive y && y.isNumber()) {
            float scale = hud.get("scale") instanceof JsonPrimitive s && s.isNumber() ? s.getAsFloat() : 1f;
            e.hud = new Hud(clampOffset(round(x.getAsDouble())), clampOffset(round(y.getAsDouble())),
                    HudPosition.clampScale(scale), string(hud, "anchor"));
        }
        return e;
    }

    private static int round(double v) {
        return Double.isFinite(v) ? (int) Math.max(-1e6, Math.min(1e6, Math.round(v))) : 0;
    }

    private static long time(JsonElement e) {
        if (e instanceof JsonPrimitive p && p.isNumber()) {
            double v = p.getAsDouble();
            return Double.isFinite(v) && v > 0 ? (long) Math.min(v, 9.0e15) : 0L;
        }
        return 0L;
    }

    private static String string(JsonObject o, String key) {
        return o.get(key) instanceof JsonPrimitive p && p.isString() ? p.getAsString() : null;
    }

    /** The JSON object of this config; the times only when {@code withTimes} (never in a share code). */
    public JsonObject toJsonObject(boolean withTimes) {
        JsonObject o = new JsonObject();
        o.addProperty("schema", SCHEMA);
        o.addProperty("kind", KIND);
        o.addProperty("name", name);
        if (withTimes) {
            o.addProperty("createdAt", createdAt);
            o.addProperty("updatedAt", updatedAt);
        }
        if (accent != null) {
            o.addProperty("accent", accent);
        }
        if (hudStyle != null) {
            o.addProperty("hudStyle", hudStyle);
        }
        JsonObject mods = new JsonObject();
        for (Map.Entry<String, Entry> m : modules.entrySet()) {
            Entry e = m.getValue();
            JsonObject value = new JsonObject();
            if (e.enabled != null) {
                value.addProperty("enabled", e.enabled);
            }
            JsonObject settings = new JsonObject();
            e.settings.forEach(settings::add);
            value.add("settings", settings);
            if (e.hud != null) {
                JsonObject hud = new JsonObject();
                hud.addProperty("x", e.hud.x());
                hud.addProperty("y", e.hud.y());
                hud.addProperty("scale", e.hud.scale());
                hud.addProperty("anchor", e.hud.anchor());
                value.add("hud", hud);
            }
            mods.add(m.getKey(), value);
        }
        o.add("modules", mods);
        return o;
    }

    /** Text of the config file. */
    public String toFileJson() {
        return PRETTY.toJson(toJsonObject(true));
    }

    /** Compact text for a share code: no times. */
    public String toCodeJson() {
        return COMPACT.toJson(toJsonObject(false));
    }

    /** A copy with its own maps, so a stored config never changes with the live one. */
    public NamedConfig copy() {
        NamedConfig c = new NamedConfig();
        c.id = id;
        c.builtIn = builtIn;
        c.nameKey = nameKey;
        c.name = name;
        c.createdAt = createdAt;
        c.updatedAt = updatedAt;
        c.accent = accent;
        c.hudStyle = hudStyle;
        modules.forEach((k, e) -> {
            Entry n = new Entry();
            n.enabled = e.enabled;
            n.settings.putAll(e.settings);
            n.hud = e.hud;
            c.modules.put(k, n);
        });
        return c;
    }
}
