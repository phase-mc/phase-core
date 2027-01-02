package dev.phasecore.storage;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * chests.json: the containers of one world. Words that repeat (ids, names, searched texts) are written once in
 * {@code texts} and named by their number. Anything broken is skipped entry by entry. The format is in docs/contract.md.
 */
public final class StorageFile {
    public static final int SCHEMA = 1;
    private static final int LIMIT = 30_000_000;
    private static final int MAX_TEXT = 4000;
    private static final int MAX_NAME = 100;
    /** A large chest full of full shulker boxes. */
    private static final int MAX_ITEMS = 54 * 28;
    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();

    private StorageFile() {
    }

    // ---- writing --------------------------------------------------------------------------------

    private static final class Texts {
        final Map<String, Integer> numbers = new LinkedHashMap<>();

        int of(String text) {
            return text == null ? -1 : numbers.computeIfAbsent(text, t -> numbers.size());
        }
    }

    /** @param key the server the file belongs to, null for a world of one's own */
    public static String write(String key, List<Storage> all) {
        Texts texts = new Texts();
        JsonArray chests = new JsonArray();
        for (Storage s : all) {
            JsonObject c = new JsonObject();
            c.add("at", spot(s.at()));
            if (s.other() != null) {
                c.add("other", spot(s.other()));
            }
            c.addProperty("dimension", texts.of(s.dimension()));
            c.addProperty("block", texts.of(s.block()));
            if (s.name() != null) {
                c.addProperty("name", s.name());
            }
            c.addProperty("seen", s.seen());
            JsonArray items = new JsonArray();
            for (StoredItem item : s.items()) {
                JsonArray i = new JsonArray();
                i.add(texts.of(item.id()));
                i.add(item.count());
                i.add(texts.of(item.text()));
                i.add(texts.of(item.name()));
                i.add(texts.of(item.box()));
                items.add(i);
            }
            c.add("items", items);
            chests.add(c);
        }
        JsonObject o = new JsonObject();
        o.addProperty("schema", SCHEMA);
        if (key != null) {
            o.addProperty("world", key);
        }
        JsonArray words = new JsonArray();
        texts.numbers.keySet().forEach(words::add);
        o.add("texts", words);
        o.add("chests", chests);
        return GSON.toJson(o);
    }

    private static JsonArray spot(Storage.Spot s) {
        JsonArray a = new JsonArray();
        a.add(s.x());
        a.add(s.y());
        a.add(s.z());
        return a;
    }

    // ---- reading --------------------------------------------------------------------------------

    /** Empty when the text is no file of a known schema, or belongs to another server. */
    public static Optional<StorageList> parse(String json, String key) {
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
        if (whole(o.get("schema"), 0) != SCHEMA || key != null && !key.equals(text(o.get("world")))) {
            return Optional.empty();
        }
        List<String> texts = new ArrayList<>();
        if (o.get("texts") instanceof JsonArray words) {
            for (JsonElement w : words) {
                String t = text(w);
                texts.add(t == null || t.length() > MAX_TEXT ? null : t);
            }
        }
        StorageList out = new StorageList();
        if (o.get("chests") instanceof JsonArray chests) {
            for (JsonElement e : chests) {
                Storage s = e instanceof JsonObject c ? storage(c, texts) : null;
                if (s != null) {
                    out.put(s);
                }
            }
        }
        return Optional.of(out);
    }

    private static Storage storage(JsonObject c, List<String> texts) {
        Storage.Spot at = spot(c.get("at"));
        Storage.Spot other = spot(c.get("other"));
        String dimension = pick(c.get("dimension"), texts);
        String block = pick(c.get("block"), texts);
        if (at == null || c.has("other") && other == null || !id(dimension) || !id(block)) {
            return null;
        }
        List<StoredItem> items = new ArrayList<>();
        if (c.get("items") instanceof JsonArray list) {
            for (JsonElement e : list) {
                if (e instanceof JsonArray i && i.size() >= 5 && items.size() < MAX_ITEMS) {
                    String id = pick(i.get(0), texts);
                    String text = pick(i.get(2), texts);
                    long count = whole(i.get(1), 0);
                    if (id(id) && text != null && count > 0 && count <= Integer.MAX_VALUE / 2) {
                        items.add(new StoredItem(id, (int) count, name(pick(i.get(3), texts)), text, name(pick(i.get(4), texts))));
                    }
                }
            }
        }
        return Storage.of(at, other, dimension, block, name(text(c.get("name"))), whole(c.get("seen"), 0), items);
    }

    /** A name as it is shown: one line without formatting codes. Null when nothing is left. */
    public static String name(String raw) {
        if (raw == null) {
            return null;
        }
        StringBuilder b = new StringBuilder();
        raw.codePoints().filter(p -> !Character.isISOControl(p) && p != '§' && Character.getType(p) != Character.SURROGATE)
                .limit(MAX_NAME).forEach(b::appendCodePoint);
        String s = b.toString().strip();
        return s.isEmpty() ? null : s;
    }

    /** A searched text short enough to be kept. */
    public static String cut(String text) {
        return text.length() > MAX_TEXT ? text.substring(0, MAX_TEXT) : text;
    }

    private static boolean id(String s) {
        return s != null && s.length() <= 200 && s.matches("[a-z0-9_.-]+:[a-z0-9_./-]+");
    }

    private static String pick(JsonElement e, List<String> texts) {
        long i = whole(e, -1);
        return i >= 0 && i < texts.size() ? texts.get((int) i) : null;
    }

    private static Storage.Spot spot(JsonElement e) {
        if (!(e instanceof JsonArray a) || a.size() != 3) {
            return null;
        }
        long x = whole(a.get(0), Long.MAX_VALUE);
        long y = whole(a.get(1), Long.MAX_VALUE);
        long z = whole(a.get(2), Long.MAX_VALUE);
        return in(x) && in(y) && in(z) ? new Storage.Spot((int) x, (int) y, (int) z) : null;
    }

    private static boolean in(long v) {
        return v >= -LIMIT && v <= LIMIT;
    }

    private static String text(JsonElement e) {
        return e instanceof JsonPrimitive p && p.isString() ? p.getAsString() : null;
    }

    private static long whole(JsonElement e, long missing) {
        if (e instanceof JsonPrimitive p && p.isNumber()) {
            try {
                double v = p.getAsDouble();
                if (Double.isFinite(v) && Math.abs(v) < 9.0e15) {
                    return (long) Math.floor(v);
                }
            } catch (NumberFormatException x) {
                return missing;
            }
        }
        return missing;
    }
}
