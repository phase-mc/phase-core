package dev.phasecore.waypoint;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import dev.phasecore.ui.core.Colors;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * waypoints.json. In a world folder the file holds the marks of that world; in the config folder it holds a map of
 * servers. Anything broken or unknown is skipped entry by entry. The format is in docs/contract.md.
 */
public final class WaypointFile {
    public static final int SCHEMA = 1;
    /** Servers kept in the shared file; past that the oldest ones without marks go first. */
    static final int MAX_WORLDS = 500;
    private static final int MAX_KEY = 300;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private WaypointFile() {
    }

    /** Empty when the text is no waypoints file of a known schema. */
    public static Optional<WaypointList> parseWorld(String json) {
        return root(json).map(WaypointFile::list);
    }

    public static Optional<Map<String, WaypointList>> parseServers(String json) {
        return root(json).map(o -> {
            Map<String, WaypointList> out = new LinkedHashMap<>();
            if (o.get("servers") instanceof JsonObject servers) {
                for (Map.Entry<String, JsonElement> e : servers.entrySet()) {
                    if (!e.getKey().isBlank() && e.getKey().length() <= MAX_KEY && e.getValue() instanceof JsonObject w) {
                        WaypointList list = list(w);
                        if (!list.isEmpty()) {
                            out.put(e.getKey(), list);
                        }
                    }
                }
            }
            return out;
        });
    }

    private static Optional<JsonObject> root(String json) {
        try {
            JsonElement root = JsonParser.parseString(json);
            if (root.isJsonObject() && whole(root.getAsJsonObject(), "schema", 0) == SCHEMA) {
                return Optional.of(root.getAsJsonObject());
            }
        } catch (JsonParseException | IllegalStateException e) {
            // not ours
        }
        return Optional.empty();
    }

    private static WaypointList list(JsonObject o) {
        WaypointList out = new WaypointList();
        if (o.get("marks") instanceof JsonArray marks) {
            for (JsonElement e : marks) {
                if (e instanceof JsonObject m) {
                    String name = Waypoint.cleanName(text(m, "name"));
                    int[] at = place(m);
                    String dimension = dimension(m);
                    if (name != null && at != null && dimension != null) {
                        int color = Colors.parseHex(String.valueOf(text(m, "color")), Colors.SUN) | 0xFF000000;
                        boolean visible = !(m.get("visible") instanceof JsonPrimitive p && p.isBoolean()) || p.getAsBoolean();
                        out.add(new Waypoint(name, at[0], at[1], at[2], dimension, color, visible, whole(m, "created", 0)));
                    }
                }
            }
        }
        if (o.get("death") instanceof JsonObject d) {
            int[] at = place(d);
            String dimension = dimension(d);
            if (at != null && dimension != null) {
                out.setDeath(new DeathPoint(at[0], at[1], at[2], dimension, whole(d, "time", 0)));
            }
        }
        return out;
    }

    private static int[] place(JsonObject o) {
        long x = whole(o, "x", Long.MAX_VALUE);
        long y = whole(o, "y", Long.MAX_VALUE);
        long z = whole(o, "z", Long.MAX_VALUE);
        long max = Waypoint.LIMIT;
        return Math.abs(x) <= max && Math.abs(y) <= max && Math.abs(z) <= max ? new int[]{(int) x, (int) y, (int) z} : null;
    }

    /** A dimension id: "namespace:path" in the characters the game allows. */
    private static String dimension(JsonObject o) {
        String s = text(o, "dimension");
        return s != null && s.length() <= 200 && s.matches("[a-z0-9_.-]+:[a-z0-9_./-]+") ? s : null;
    }

    private static String text(JsonObject o, String key) {
        return o.get(key) instanceof JsonPrimitive p && p.isString() ? p.getAsString() : null;
    }

    private static long whole(JsonObject o, String key, long missing) {
        if (o.get(key) instanceof JsonPrimitive p && p.isNumber()) {
            double v;
            try {
                v = p.getAsDouble();
            } catch (NumberFormatException e) {
                return missing;
            }
            if (Double.isFinite(v) && Math.abs(v) < 9.0e15) {
                return (long) Math.floor(v);
            }
        }
        return missing;
    }

    public static String world(WaypointList list) {
        JsonObject o = new JsonObject();
        o.addProperty("schema", SCHEMA);
        fill(o, list);
        return GSON.toJson(o);
    }

    public static String servers(Map<String, WaypointList> worlds) {
        JsonObject o = new JsonObject();
        o.addProperty("schema", SCHEMA);
        JsonObject servers = new JsonObject();
        int spare = (int) worlds.values().stream().filter(w -> !w.isEmpty()).count() - MAX_WORLDS;
        for (Map.Entry<String, WaypointList> e : worlds.entrySet()) {
            WaypointList list = e.getValue();
            if (list.isEmpty()) {
                continue;
            }
            if (spare > 0 && list.marks().isEmpty()) {
                spare--;
                continue;
            }
            JsonObject w = new JsonObject();
            fill(w, list);
            servers.add(e.getKey(), w);
        }
        o.add("servers", servers);
        return GSON.toJson(o);
    }

    private static void fill(JsonObject o, WaypointList list) {
        JsonArray marks = new JsonArray();
        for (Waypoint m : list.marks()) {
            JsonObject w = new JsonObject();
            w.addProperty("name", m.name());
            at(w, m.x(), m.y(), m.z(), m.dimension());
            w.addProperty("color", Colors.toHex(m.color()));
            w.addProperty("visible", m.visible());
            w.addProperty("created", m.created());
            marks.add(w);
        }
        o.add("marks", marks);
        DeathPoint d = list.death();
        if (d != null) {
            JsonObject w = new JsonObject();
            at(w, d.x(), d.y(), d.z(), d.dimension());
            w.addProperty("time", d.time());
            o.add("death", w);
        }
    }

    private static void at(JsonObject o, int x, int y, int z, String dimension) {
        o.addProperty("x", x);
        o.addProperty("y", y);
        o.addProperty("z", z);
        o.addProperty("dimension", dimension);
    }
}
