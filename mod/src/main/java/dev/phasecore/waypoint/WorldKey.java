package dev.phasecore.waypoint;

import dev.phasecore.lan.LanGuest;
import dev.phasecore.policy.Hosts;

import java.util.Optional;

/** Names a world of someone else in the shared waypoints file, the same way on every visit. */
public final class WorldKey {
    private static final int GAME_PORT = 25565;

    private WorldKey() {
    }

    public static String realm(String name) {
        return "realm:" + clean(name);
    }

    /** A world found on the home network: its address changes with every opening, its title does not. */
    public static String lan(String title) {
        return "lan:" + clean(title);
    }

    /**
     * A server by its address. A friend's world in Phase LAN is joined through a local port that is new every time, so
     * it is named after the friend and the world instead.
     */
    public static String server(String host, int port, Optional<LanGuest> friend) {
        String h = Hosts.normalize(host);
        if (h.isEmpty()) {
            return null;
        }
        if (friend.isPresent() && friend.get().port() == port && Hosts.isLocal(h)) {
            return "friend:" + clean(friend.get().hostName()) + "/" + clean(friend.get().world());
        }
        return port == GAME_PORT ? h : h.indexOf(':') >= 0 ? "[" + h + "]:" + port : h + ":" + port;
    }

    private static String clean(String s) {
        String t = s == null ? "" : s.strip();
        return t.length() > 100 ? t.substring(0, 100) : t;
    }
}
