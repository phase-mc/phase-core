package dev.phasecore.sync;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import dev.phasecore.config.ConfigIO;
import dev.phasecore.ui.core.ThemeAccent;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

/**
 * Reads launcher-sync.json leniently and rewrites only its "language" and "accent" fields; every other field (the
 * theme too, which the game ignores: its screens are always on the night side) stays as the launcher wrote it.
 */
public final class LauncherSyncIO {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final long MAX_BYTES = 64 * 1024;

    private LauncherSyncIO() {
    }

    public static Optional<LauncherSync> parse(String json) {
        JsonObject object = parseObject(json);
        if (object == null) {
            return Optional.empty();
        }
        String language = string(object, "language");
        if (!LauncherSync.RU.equals(language) && !LauncherSync.EN.equals(language)) {
            language = null;
        }
        int schema = 0;
        JsonElement schemaElement = object.get("schema");
        if (schemaElement != null && schemaElement.isJsonPrimitive() && schemaElement.getAsJsonPrimitive().isNumber()) {
            schema = schemaElement.getAsInt();
        }
        String accent = string(object, "accent");
        if (!ThemeAccent.known(accent)) {
            accent = null;
        }
        return Optional.of(new LauncherSync(schema, language, string(object, "profileId"), string(object, "profileName"),
                string(object, "fpsPreset"), string(object, "launcherVersion"), accent));
    }

    public static Optional<LauncherSync> read(Path file) {
        try {
            if (!Files.isRegularFile(file) || Files.size(file) > MAX_BYTES) {
                return Optional.empty();
            }
            return parse(Files.readString(file, StandardCharsets.UTF_8));
        } catch (IOException e) {
            return Optional.empty();
        }
    }

    /**
     * Sets "language" and keeps every other field as the launcher wrote it.
     * A missing or broken file is replaced by a minimal one.
     */
    public static String withLanguage(String existingJson, String language) {
        if (!LauncherSync.RU.equals(language) && !LauncherSync.EN.equals(language)) {
            throw new IllegalArgumentException("Unsupported language " + language);
        }
        return withField(existingJson, "language", language);
    }

    /** Sets "accent" and keeps every other field as the launcher wrote it. */
    public static String withAccent(String existingJson, String accent) {
        if (!ThemeAccent.known(accent)) {
            throw new IllegalArgumentException("Unsupported accent " + accent);
        }
        return withField(existingJson, "accent", accent);
    }

    private static String withField(String existingJson, String key, String value) {
        JsonObject object = existingJson == null ? null : parseObject(existingJson);
        if (object == null) {
            object = new JsonObject();
            object.addProperty("schema", 1);
        }
        object.addProperty(key, value);
        return GSON.toJson(object);
    }

    public static void writeLanguage(Path file, String language) throws IOException {
        ConfigIO.writeAtomic(file, withLanguage(existing(file), language));
    }

    public static void writeAccent(Path file, String accent) throws IOException {
        ConfigIO.writeAtomic(file, withAccent(existing(file), accent));
    }

    private static String existing(Path file) throws IOException {
        if (Files.isRegularFile(file) && Files.size(file) <= MAX_BYTES) {
            return Files.readString(file, StandardCharsets.UTF_8);
        }
        return null;
    }

    private static JsonObject parseObject(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            JsonElement root = JsonParser.parseString(json);
            return root.isJsonObject() ? root.getAsJsonObject() : null;
        } catch (JsonParseException | IllegalStateException e) {
            return null;
        }
    }

    private static String string(JsonObject object, String key) {
        JsonElement e = object.get(key);
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isString() ? e.getAsString() : null;
    }
}
