package dev.phasecore.config;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import dev.phasecore.module.ModuleCategory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Map;

/** JSON read and write for {@link PhaseConfig}, independent of the game. */
public final class ConfigIO {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final long MAX_BYTES = 1024 * 1024;

    private ConfigIO() {
    }

    /** The file text; the lists kept only for the moves of schema 10 are left out once they are empty. */
    public static String toJson(PhaseConfig config) {
        JsonObject tree = GSON.toJsonTree(config).getAsJsonObject();
        for (String legacy : new String[]{"presets", "friends"}) {
            if (tree.get(legacy) instanceof JsonArray list && list.isEmpty()) {
                tree.remove(legacy);
            }
        }
        return GSON.toJson(tree);
    }

    /** Parses JSON (schema 1 to 10), returns null when the content is broken or empty. */
    public static PhaseConfig fromJson(String json) {
        try {
            JsonElement root = JsonParser.parseString(json);
            if (!root.isJsonObject()) {
                return null;
            }
            JsonObject object = root.getAsJsonObject();
            migrate(object);
            PhaseConfig config = GSON.fromJson(object, PhaseConfig.class);
            return config == null ? null : config.sanitize();
        } catch (JsonParseException | IllegalStateException | ClassCastException | NumberFormatException
                 | UnsupportedOperationException e) {
            return null;
        }
    }

    /** Groups of UI preferences added in schema 3. */
    private static final String[] PREF_GROUPS = {"lobby", "pause", "screens"};

    private static int version(JsonObject object) {
        JsonElement v = object.get("schemaVersion");
        return v != null && v.isJsonPrimitive() && v.getAsJsonPrimitive().isNumber() ? v.getAsInt() : 0;
    }

    /** Forgets a widget position that was never changed, so the widget takes its new default. */
    private static void dropDefault(JsonObject hud, String id, float ax, float ay, int ox, int oy) {
        if (hud.has(id) && untouched(hud, id, ax, ay, ox, oy)) {
            hud.remove(id);
        }
    }

    /** True when the widget has no stored position, or still stands at the given default. */
    private static boolean untouched(JsonObject hud, String id, float ax, float ay, int ox, int oy) {
        HudPosition p;
        try {
            p = GSON.fromJson(hud == null ? null : hud.get(id), HudPosition.class);
        } catch (JsonParseException | NumberFormatException | IllegalStateException e) {
            return false;
        }
        return p == null || p.ax == ax && p.ay == ay && p.ox == ox && p.oy == oy && p.scale == 1f;
    }

    /**
     * Schema 1 stored modules as {"id": true}; schema 2 stores {"id": {"enabled": true, "settings": {}}}.
     * Schema 3 adds the lobby, pause and screens groups: missing groups get defaults, broken ones
     * (not an object, or values of the wrong type) are dropped instead of failing the whole file.
     * Schema 4 folds the "no_hurt_cam" and "low_fire" modules into "clean_view".
     * Schema 5 moves widgets that stood under the chat or under a grown neighbour, unless the player moved them.
     * Schema 6 does the same for the target card, which stood in front of the held item.
     * Schema 7 replaces the pair of module spaces with the categories of the Pult ("moduleSpace" becomes
     * "pultCategory") and makes the sprint status a module of its own (see {@link SprintStatusSplit}).
     * Schema 8 adds the HUD look, moves the target card left of the held sword and re-stacks the left column (sprint,
     * coordinates, effects; the CPS goes over the keystrokes; the item counter wraps instead of running into the
     * hotbar) unless the player moved them, and maps
     * colours of the v0.3 palette onto Regolith and the theme (see {@link PaletteMigration}).
     * Schema 9 adds the friends list (missing or broken lists become empty, broken entries are dropped) and moves the
     * hit sound of the hit effects into the module of its own, "hit_sounds" (see {@link #moveHitSound}).
     * Schema 10 adds "activeConfig"; the saved presets move into {@code configs/} and the friends into friends.json
     * (see ConfigManager), after which both lists are no longer written here.
     */
    static void migrate(JsonObject object) {
        for (String boolKey : new String[]{"reducedMotion", "zoomConflictCleared", "rawInputInitialized",
                "startDefaultsApplied"}) {
            JsonElement v = object.get(boolKey);
            if (v != null && (!v.isJsonPrimitive() || !v.getAsJsonPrimitive().isBoolean())) {
                object.remove(boolKey);
            }
        }
        JsonElement uiScale = object.get("uiScale");
        if (uiScale != null && (!uiScale.isJsonPrimitive() || !uiScale.getAsJsonPrimitive().isNumber())) {
            object.remove("uiScale");
        }
        for (String textKey : new String[]{"moduleSpace", "pultCategory", "theme", "accent", "hudLook", "activeConfig"}) {
            JsonElement v = object.get(textKey);
            if (v != null && !v.isJsonPrimitive()) {
                object.remove(textKey);
            }
        }
        if (version(object) < 4 && object.get("hud") instanceof JsonObject hud) {
            // these two used to start under the coordinates and under the server's sidebar; moved ones stay
            dropDefault(hud, "sprint_status", 0f, 0f, 4, 76);
            dropDefault(hud, "potion_hud", 1f, 0.5f, -4, 0);
        }
        if (version(object) < 5 && object.get("hud") instanceof JsonObject hud) {
            dropDefault(hud, "keystrokes", 0f, 1f, 4, -4);
            dropDefault(hud, "coordinates", 0f, 0f, 4, 58);
            dropDefault(hud, "sprint_status", 0f, 0f, 4, 94);
            dropDefault(hud, "potion_hud", 0f, 0.5f, 4, 0);
        }
        if (version(object) < 6 && object.get("hud") instanceof JsonObject hud) {
            dropDefault(hud, "target_hud", 0.5f, 0.5f, 96, 34);
        }
        if (version(object) < 8 && object.get("hud") instanceof JsonObject hud) {
            dropDefault(hud, "target_hud", 0.5f, 0.5f, 0, 70);
            // the left column is re-stacked so it fits 720p: sprint, then the coordinates; the CPS joins the keys
            dropDefault(hud, "sprint_status", 0f, 0f, 4, 58);
            dropDefault(hud, "coordinates", 0f, 0f, 4, 76);
            dropDefault(hud, "cps", 0f, 0f, 4, 40);
            dropDefault(hud, "potion_hud", 0f, 0.5f, 4, 8);
        }
        friends(object);
        JsonElement space = object.remove("moduleSpace");
        if (version(object) < 7 && !object.has("pultCategory") && space != null) {
            object.addProperty("pultCategory", ModuleCategory.fromSpace(space.getAsString()).id());
        }
        for (String group : PREF_GROUPS) {
            JsonElement value = object.get(group);
            if (value == null) {
                continue;
            }
            if (!value.isJsonObject()) {
                object.remove(group);
                continue;
            }
            JsonObject prefs = value.getAsJsonObject();
            for (String key : java.util.List.copyOf(prefs.keySet())) {
                JsonElement v = prefs.get(key);
                if (!v.isJsonPrimitive() || !v.getAsJsonPrimitive().isBoolean()) {
                    prefs.remove(key);
                }
            }
        }
        JsonElement modules = object.get("modules");
        if (modules == null || !modules.isJsonObject()) {
            CleanViewMerge.apply(new JsonObject(), object.get("presets"));
            if (version(object) < 7) {
                SprintStatusSplit.apply(new JsonObject(), object.get("presets"));
            }
            return;
        }
        JsonObject upgraded = new JsonObject();
        for (Map.Entry<String, JsonElement> entry : modules.getAsJsonObject().entrySet()) {
            JsonElement value = entry.getValue();
            if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean()) {
                JsonObject state = new JsonObject();
                state.addProperty("enabled", value.getAsBoolean());
                upgraded.add(entry.getKey(), state);
            } else if (value.isJsonObject()) {
                upgraded.add(entry.getKey(), value);
            }
        }
        object.add("modules", upgraded);
        CleanViewMerge.apply(upgraded, object.get("presets"));
        if (version(object) < 7) {
            SprintStatusSplit.apply(upgraded, object.get("presets"));
        }
        if (version(object) < 9) {
            moveHitSound(upgraded);
        }
        if (version(object) < 8) {
            PaletteMigration.apply(upgraded);
            // the item counter wraps on narrow screens now instead of running into the hotbar, unless it was moved
            if (untouched(object.get("hud") instanceof JsonObject hud ? hud : null, "item_counter", 0f, 1f, 4, -4)
                    && upgraded.get("item_counter") instanceof JsonObject counter
                    && counter.get("settings") instanceof JsonObject settings
                    && new JsonPrimitive("horizontal").equals(settings.get("layout"))) {
                settings.remove("layout");
            }
        }
    }

    /** Keeps only friend entries the config class can read: objects with a text name and, maybe, a text UUID. */
    private static void friends(JsonObject object) {
        JsonElement list = object.get("friends");
        if (list == null) {
            return;
        }
        if (!list.isJsonArray()) {
            object.remove("friends");
            return;
        }
        JsonArray clean = new JsonArray();
        for (JsonElement e : list.getAsJsonArray()) {
            if (e.isJsonObject() && e.getAsJsonObject().get("name") instanceof JsonPrimitive name && name.isString()) {
                JsonObject entry = new JsonObject();
                entry.add("name", name);
                if (e.getAsJsonObject().get("uuid") instanceof JsonPrimitive uuid && uuid.isString()) {
                    entry.add("uuid", uuid);
                }
                clean.add(entry);
            }
        }
        object.add("friends", clean);
    }

    /**
     * The hit sound and its volume lived in the hit effects up to schema 8. A chosen sound becomes the "hit_sounds"
     * module, switched like the effects were, with the same sound for a win (it used to play lower then).
     */
    static void moveHitSound(JsonObject modules) {
        if (!(modules.get("hit_effects") instanceof JsonObject fx) || !(fx.get("settings") instanceof JsonObject settings)) {
            return;
        }
        if (modules.has("hit_sounds")) {
            return; // the new module already has its own settings: leave the old keys alone
        }
        JsonElement sound = settings.remove("hit_fx_sound");
        JsonElement volume = settings.remove("hit_fx_volume");
        if (!(sound instanceof JsonPrimitive p) || !p.isString() || "off".equals(p.getAsString())) {
            return;
        }
        JsonObject moved = new JsonObject();
        moved.add("enabled", fx.get("enabled") instanceof JsonPrimitive on && on.isBoolean() ? on : new JsonPrimitive(false));
        JsonObject values = new JsonObject();
        values.add("hit_sound", p);
        values.add("kill_sound", p);
        if (volume instanceof JsonPrimitive v && v.isNumber()) {
            values.add("hit_sound_volume", v);
        }
        moved.add("settings", values);
        modules.add("hit_sounds", moved);
    }

    /** Schema of a parsed-as-text config; 1 when it says nothing sensible. */
    private static int schemaOf(String json) {
        try {
            JsonElement v = JsonParser.parseString(json).getAsJsonObject().get("schemaVersion");
            return v == null ? 1 : Math.max(1, v.getAsInt());
        } catch (RuntimeException e) {
            return 1;
        }
    }

    /** Keeps the file as it was before the first upgrade, once, as config.json.v&lt;schema&gt;. */
    private static void backup(Path path, int schema) {
        Path copy = path.resolveSibling(path.getFileName() + ".v" + schema);
        if (Files.exists(copy)) {
            return;
        }
        try {
            Files.copy(path, copy);
        } catch (IOException ignored) {
            // The upgrade keeps every value it knows; the copy is only a safety net.
        }
    }

    /**
     * Reads the config. A missing file gives defaults, a broken file is moved
     * aside to config.json.broken and defaults are returned.
     */
    public static PhaseConfig read(Path path) {
        if (!Files.isRegularFile(path)) {
            return new PhaseConfig();
        }
        PhaseConfig config;
        try {
            String json = Files.size(path) > MAX_BYTES ? "" : Files.readString(path, StandardCharsets.UTF_8);
            config = fromJson(json);
            int schema = config == null ? PhaseConfig.SCHEMA_VERSION : schemaOf(json);
            if (schema < PhaseConfig.SCHEMA_VERSION) {
                backup(path, schema);
            }
        } catch (IOException e) {
            config = null;
        }
        if (config == null) {
            try {
                Files.move(path, path.resolveSibling(path.getFileName() + ".broken"), StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException ignored) {
                // Defaults are still used, the next save overwrites the broken file.
            }
            return new PhaseConfig();
        }
        return config;
    }

    public static void write(Path path, PhaseConfig config) throws IOException {
        writeAtomic(path, toJson(config));
    }

    /** Writes text through a temporary file and a rename, so readers never see half a file. */
    public static void writeAtomic(Path path, String text) throws IOException {
        Path parent = path.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Path tmp = path.resolveSibling(path.getFileName() + ".tmp");
        Files.writeString(tmp, text, StandardCharsets.UTF_8);
        try {
            Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
