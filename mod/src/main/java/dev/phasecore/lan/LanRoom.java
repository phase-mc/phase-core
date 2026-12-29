package dev.phasecore.lan;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Optional;

/**
 * The room this player hosts in Phase LAN. The app writes {@code %LOCALAPPDATA%\Phase\session.json} while a room
 * is open and refreshes it every 30 seconds; the game only reads it. The format is in docs/contract.md.
 */
public record LanRoom(String code, Invite invite, int port, int players, int maxPlayers, int waiting) {
    public enum Invite { PENDING, READY, UNAVAILABLE, OFF }

    /** The page opens Phase LAN with the code filled in; the code after # never reaches the web server. */
    static final String LINK = "https://phase.yeskendir.com/join/#";
    static final long MAX_AGE_MS = 90_000L;
    private static final long MAX_BYTES = 16 * 1024;
    private static final int SCHEMA = 1;
    /** Crockford base32 without 0 and 1. */
    private static final String ALPHABET = "23456789ABCDEFGHJKMNPQRSTVWXYZ";

    /** Link for a chat, or null while there is no working code. */
    public String link() {
        return code == null ? null : LINK + code;
    }

    /** The file's object when it is fresh, of the known schema and for this role. */
    static Optional<JsonObject> session(String text, long now, String role) {
        try {
            JsonElement root = JsonParser.parseString(text);
            if (!root.isJsonObject()) {
                return Optional.empty();
            }
            JsonObject o = root.getAsJsonObject();
            return number(o, "schema") == SCHEMA && Math.abs(now - number(o, "updated_at")) <= MAX_AGE_MS
                    && role.equals(string(o, "role")) ? Optional.of(o) : Optional.empty();
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }

    /** Empty: a friend's room, a stale or foreign file. A code is kept only while it works. */
    static Optional<LanRoom> parse(String text, long now) {
        JsonObject o = session(text, now, "host").orElse(null);
        if (o == null) {
            return Optional.empty();
        }
        try {
            String code = code(string(o, "code"));
            String state = String.valueOf(string(o, "code_state"));
            Invite invite = switch (state) {
                case "ready" -> code != null ? Invite.READY : Invite.PENDING;
                case "unavailable" -> Invite.UNAVAILABLE;
                case "off" -> Invite.OFF;
                default -> Invite.PENDING;
            };
            return Optional.of(new LanRoom(invite == Invite.READY ? code : null, invite, (int) number(o, "port"),
                    (int) number(o, "players"), (int) number(o, "max_players"), (int) number(o, "waiting")));
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }

    static String string(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isString() ? e.getAsString() : null;
    }

    static long number(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isNumber() ? e.getAsLong() : 0L;
    }

    static String code(String raw) {
        if (raw == null) {
            return null;
        }
        String c = raw.toUpperCase(Locale.ROOT);
        if (c.length() != 7 || c.charAt(3) != '-') {
            return null;
        }
        for (int i = 0; i < c.length(); i++) {
            if (i != 3 && ALPHABET.indexOf(c.charAt(i)) < 0) {
                return null;
            }
        }
        return c;
    }

    static Optional<LanRoom> read(Path file, long now) {
        return text(file).flatMap(t -> parse(t, now));
    }

    static Optional<String> text(Path file) {
        try {
            return Files.size(file) > MAX_BYTES ? Optional.empty() : Optional.of(Files.readString(file, StandardCharsets.UTF_8));
        } catch (IOException e) {
            return Optional.empty();
        }
    }

    static Optional<Path> file() {
        String dir = System.getenv("LOCALAPPDATA");
        if (dir == null || dir.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(Path.of(dir.trim()).resolve("Phase").resolve("session.json"));
        } catch (InvalidPathException e) {
            return Optional.empty();
        }
    }

    static Optional<LanRoom> read() {
        return file().flatMap(f -> read(f, System.currentTimeMillis()));
    }
}
