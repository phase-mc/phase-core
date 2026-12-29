package dev.phasecore.lan;

import com.google.gson.JsonObject;

import java.util.Optional;

/** A friend's world this player is connected to through Phase LAN, from the same file as {@link LanRoom}. */
public record LanGuest(int port, String hostName, String world) {
    static Optional<LanGuest> parse(String text, long now) {
        return LanRoom.session(text, now, "guest").flatMap(LanGuest::of);
    }

    private static Optional<LanGuest> of(JsonObject o) {
        int port = (int) LanRoom.number(o, "port");
        String world = LanRoom.string(o, "world");
        return port > 0 && port <= 65535 && world != null && !world.isBlank()
                ? Optional.of(new LanGuest(port, LanRoom.string(o, "host_name"), world)) : Optional.empty();
    }

    public static Optional<LanGuest> read() {
        return LanRoom.file().flatMap(f -> LanRoom.text(f)).flatMap(t -> parse(t, System.currentTimeMillis()));
    }
}
