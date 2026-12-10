package dev.phasecore.skin;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Read-only view of the launcher's skin and cape libraries ({@code <appData>/skins/library.json},
 * {@code <appData>/capes/library.json}). Ids are checked against {@code [a-z0-9-]{1,40}} before they
 * become file names, names are cleaned for display.
 */
public final class LauncherLibrary {
    public static final String[] BUILTIN_CAPES = {"new-moon", "crescent", "full-moon", "eclipse"};
    private static final long MAX_BYTES = 512 * 1024;
    private static final int MAX_ENTRIES = 256;

    public record SkinEntry(String id, String name, String source, String nick, boolean slim) {
    }

    public record CapeEntry(String id, String name, boolean builtIn) {
    }

    public record Skins(List<SkinEntry> skins, String activeId) {
    }

    public record Capes(List<CapeEntry> custom, String activeId) {
    }

    private LauncherLibrary() {
    }

    public static boolean safeId(String id) {
        return id != null && id.matches("[a-z0-9-]{1,40}");
    }

    public static boolean isBuiltinCape(String id) {
        for (String b : BUILTIN_CAPES) {
            if (b.equals(id)) {
                return true;
            }
        }
        return false;
    }

    public static Skins parseSkins(String json) {
        JsonObject root = object(json);
        List<SkinEntry> out = new ArrayList<>();
        String active = null;
        if (root != null) {
            JsonElement list = root.get("skins");
            if (list != null && list.isJsonArray()) {
                for (JsonElement e : list.getAsJsonArray()) {
                    if (out.size() >= MAX_ENTRIES || !e.isJsonObject()) {
                        continue;
                    }
                    JsonObject o = e.getAsJsonObject();
                    String id = str(o, "id");
                    if (!safeId(id)) {
                        continue;
                    }
                    String source = str(o, "source");
                    if (!"mojang".equals(source) && !"file".equals(source) && !"builtin".equals(source)) {
                        source = "file";
                    }
                    out.add(new SkinEntry(id, cleanName(str(o, "name"), id), source, cleanName(str(o, "nick"), ""),
                            bool(o, "slim")));
                }
            }
            active = str(root, "activeId");
        }
        return new Skins(List.copyOf(out), safeId(active) ? active : null);
    }

    public static Capes parseCapes(String json) {
        JsonObject root = object(json);
        List<CapeEntry> out = new ArrayList<>();
        String active = null;
        if (root != null) {
            JsonElement list = root.get("custom");
            if (list != null && list.isJsonArray()) {
                JsonArray array = list.getAsJsonArray();
                for (JsonElement e : array) {
                    if (out.size() >= MAX_ENTRIES || !e.isJsonObject()) {
                        continue;
                    }
                    JsonObject o = e.getAsJsonObject();
                    String id = str(o, "id");
                    if (!safeId(id) || isBuiltinCape(id)) {
                        continue;
                    }
                    out.add(new CapeEntry(id, cleanName(str(o, "name"), id), false));
                }
            }
            active = str(root, "activeId");
        }
        return new Capes(List.copyOf(out), safeId(active) ? active : null);
    }

    public static Skins readSkins(Path launcherData) {
        return parseSkins(readText(launcherData.resolve("skins").resolve("library.json")));
    }

    public static Capes readCapes(Path launcherData) {
        return parseCapes(readText(launcherData.resolve("capes").resolve("library.json")));
    }

    /** Display name: control characters removed, at most 32 characters, fallback when empty. */
    public static String cleanName(String raw, String fallback) {
        if (raw == null) {
            return fallback;
        }
        StringBuilder sb = new StringBuilder();
        int[] cps = raw.codePoints().toArray();
        for (int i = 0; i < cps.length && sb.codePointCount(0, sb.length()) < 32; i++) {
            int cp = cps[i];
            if (cp == 0xA7) {
                i++; // formatting code: drop the marker and its argument
                continue;
            }
            if (!Character.isISOControl(cp)) {
                sb.appendCodePoint(cp);
            }
        }
        String s = sb.toString().trim();
        return s.isEmpty() ? fallback : s;
    }

    private static String readText(Path file) {
        try {
            if (!Files.isRegularFile(file) || Files.size(file) > MAX_BYTES) {
                return null;
            }
            return Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            return null;
        }
    }

    private static JsonObject object(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            JsonElement e = JsonParser.parseString(json);
            return e.isJsonObject() ? e.getAsJsonObject() : null;
        } catch (JsonParseException | IllegalStateException e) {
            return null;
        }
    }

    private static String str(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isString() ? e.getAsString() : null;
    }

    private static boolean bool(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isBoolean() && e.getAsBoolean();
    }
}
