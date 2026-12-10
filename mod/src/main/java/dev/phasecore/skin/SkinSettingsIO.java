package dev.phasecore.skin;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import dev.phasecore.config.ConfigIO;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;

/**
 * Reads and writes skin.json. Writes keep every field the mod does not know, so a newer launcher's fields survive the
 * in-game wardrobe and the mascot picker of the Pult.
 */
public final class SkinSettingsIO {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final long MAX_BYTES = 64 * 1024;

    private SkinSettingsIO() {
    }

    public static Optional<SkinSettings> parse(String json) {
        try {
            JsonElement root = JsonParser.parseString(json);
            if (!root.isJsonObject()) {
                return Optional.empty();
            }
            JsonObject object = root.getAsJsonObject();
            // a mascot of the wrong type means "none"; it must not cost the player the skin and the cape
            if (object.has("mascot") && !(object.get("mascot") instanceof JsonPrimitive p && p.isString())) {
                object.remove("mascot");
            }
            SkinSettings settings = GSON.fromJson(object, SkinSettings.class);
            return settings == null ? Optional.empty() : Optional.of(settings.sanitize());
        } catch (JsonParseException | IllegalStateException | NumberFormatException | UnsupportedOperationException e) {
            return Optional.empty();
        }
    }

    public static Optional<SkinSettings> read(Path file) {
        String text = text(file);
        return text == null ? Optional.empty() : parse(text);
    }

    private static String text(Path file) {
        try {
            if (!Files.isRegularFile(file) || Files.size(file) > MAX_BYTES) {
                return null;
            }
            return Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            return null;
        }
    }

    /**
     * The stored text before a write: null when there is no file yet (a write starts from an empty object). A file that
     * exists but can't be read right now (too big, not a regular file, locked while the launcher writes it) stops the
     * write, so a passing read error never costs the player the skin, the cape and the other fields.
     */
    private static String textForWrite(Path file) throws IOException {
        if (Files.notExists(file, LinkOption.NOFOLLOW_LINKS)) {
            return null;
        }
        if (!Files.isRegularFile(file) || Files.size(file) > MAX_BYTES) {
            throw new IOException("skin.json can't be read safely: " + file.getFileName());
        }
        return Files.readString(file, StandardCharsets.UTF_8);
    }

    /** The object stored now, or an empty one when the file is missing or broken. */
    private static JsonObject existing(String json) {
        if (json == null) {
            return new JsonObject();
        }
        try {
            JsonElement root = JsonParser.parseString(json);
            return root.isJsonObject() ? root.getAsJsonObject() : new JsonObject();
        } catch (JsonParseException | IllegalStateException e) {
            return new JsonObject();
        }
    }

    public static String toJson(SkinSettings settings) {
        return GSON.toJson(settings.copy().sanitize());
    }

    /** The known fields of {@code settings} laid over the stored object; other fields stay as they are. */
    public static String merged(String existingJson, SkinSettings settings) {
        JsonObject out = existing(existingJson);
        JsonObject known = GSON.toJsonTree(settings.copy().sanitize()).getAsJsonObject();
        for (Map.Entry<String, JsonElement> e : known.entrySet()) {
            out.add(e.getKey(), e.getValue());
        }
        return GSON.toJson(out);
    }

    /**
     * The stored object with only the mascot changed. Null for a mascot outside the contract, so nothing is written.
     */
    public static String withMascot(String existingJson, String mascot) {
        if (!SkinSettings.knownMascot(mascot)) {
            return null;
        }
        JsonObject out = existing(existingJson);
        out.addProperty("mascot", mascot);
        return GSON.toJson(out);
    }

    public static void write(Path file, SkinSettings settings) throws IOException {
        ConfigIO.writeAtomic(file, merged(textForWrite(file), settings));
    }

    /** Writes only the mascot (atomically, other fields kept); false for an unknown mascot, which is never written. */
    public static boolean writeMascot(Path file, String mascot) throws IOException {
        String json = withMascot(textForWrite(file), mascot);
        if (json == null) {
            return false;
        }
        ConfigIO.writeAtomic(file, json);
        return true;
    }
}
