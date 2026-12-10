package dev.phasecore.combat;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * friends.json: the friends shared by every profile. The launcher writes a copy before each start; the game reads it,
 * and writes it back when a friend is added or removed in game. Names are checked as in the contract (3 to 16 of
 * {@code [A-Za-z0-9_]}, no repeats in any case, at most 200); anything unknown is skipped. Free of game classes.
 */
public final class FriendsFile {
    public static final int SCHEMA = 1;
    /** 200 friends take some 20 KB; a larger file is no friends list. */
    public static final long MAX_BYTES = 256 * 1024;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().serializeNulls().create();

    /** The contents: when the list changed last (epoch ms, 0 when unknown) and the friends. */
    public record Data(long updatedAt, List<FriendList.Entry> friends) {
    }

    private FriendsFile() {
    }

    /** Empty when the text is no object; otherwise the clean list. */
    public static Optional<Data> parse(String json) {
        JsonObject o;
        try {
            JsonElement root = JsonParser.parseString(json);
            if (!root.isJsonObject()) {
                return Optional.empty();
            }
            o = root.getAsJsonObject();
        } catch (JsonParseException | IllegalStateException e) {
            return Optional.empty();
        }
        long updatedAt = 0L;
        if (o.get("updatedAt") instanceof JsonPrimitive p && p.isNumber()) {
            double v = p.getAsDouble();
            updatedAt = Double.isFinite(v) && v > 0 ? (long) Math.min(v, 9.0e15) : 0L;
        }
        List<FriendList.Entry> raw = new ArrayList<>();
        if (o.get("friends") instanceof JsonArray list) {
            for (JsonElement e : list) {
                if (e instanceof JsonObject f && f.get("name") instanceof JsonPrimitive name && name.isString()) {
                    String uuid = f.get("uuid") instanceof JsonPrimitive u && u.isString() ? u.getAsString() : null;
                    raw.add(new FriendList.Entry(name.getAsString(), uuid));
                }
            }
        }
        FriendList clean = new FriendList();
        clean.load(raw);
        return Optional.of(new Data(updatedAt, clean.export()));
    }

    /** Empty when there is no readable file. */
    public static Optional<Data> read(Path file) {
        try {
            if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) || Files.size(file) > MAX_BYTES) {
                return Optional.empty();
            }
            return parse(Files.readString(file, StandardCharsets.UTF_8));
        } catch (IOException | RuntimeException e) {
            return Optional.empty();
        }
    }

    public static String toJson(List<FriendList.Entry> friends, long updatedAt) {
        JsonObject o = new JsonObject();
        o.addProperty("schema", SCHEMA);
        o.addProperty("updatedAt", updatedAt);
        JsonArray list = new JsonArray();
        for (FriendList.Entry e : friends) {
            JsonObject f = new JsonObject();
            f.addProperty("name", e.name);
            // the contract's type is "string | null": a friend added by name only gets an explicit null
            f.add("uuid", e.uuid == null ? com.google.gson.JsonNull.INSTANCE : new JsonPrimitive(e.uuid));
            list.add(f);
        }
        o.add("friends", list);
        return GSON.toJson(o);
    }

    public static void write(Path file, List<FriendList.Entry> friends, long updatedAt) throws IOException {
        ConfigIO.writeAtomic(file, toJson(friends, updatedAt));
    }
}
