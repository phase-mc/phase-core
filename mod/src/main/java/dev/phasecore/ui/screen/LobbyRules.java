package dev.phasecore.ui.screen;

import java.util.List;
import java.util.Locale;

/**
 * Rules of the lobby that need no game classes: what the «Continue» card offers, how long ago something was
 * played and the plural form of a count.
 */
public final class LobbyRules {
    public enum Kind { NONE, WORLD, SERVER }

    /** What «Continue» offers: the newest world, a server of servers.dat by index, or nothing. */
    public record Pick(Kind kind, int server) {
        public static final Pick NONE = new Pick(Kind.NONE, -1);
        public static final Pick WORLD = new Pick(Kind.WORLD, -1);

        public static Pick server(int index) {
            return new Pick(Kind.SERVER, index);
        }
    }

    /** How long ago, in the largest whole unit up to days; {@code DATE} past a month. */
    public enum Unit { NOW, MINUTES, HOURS, DAYS, DATE }

    public record Ago(Unit unit, long count) {
    }

    private static final long MINUTE = 60_000L;
    private static final long HOUR = 60 * MINUTE;
    private static final long DAY = 24 * HOUR;
    /** Past this, «Continue» shows the date instead of «N days ago». */
    private static final long MONTH = 30 * DAY;

    private LobbyRules() {
    }

    /**
     * The world or the server to continue. The server joined last wins when it is still in servers.dat and was
     * joined after the newest world was played; otherwise the newest world; with no worlds the last server of
     * servers.dat (the one added last); nothing when there are neither worlds nor servers.
     *
     * @param hasWorld      whether there is a playable world at all
     * @param worldPlayedAt last play time of the newest world, epoch ms (0 when never played)
     * @param servers       addresses of servers.dat in their order
     * @param lastServer    address of the server joined last, as recorded by the client; may be null
     * @param lastServerAt  when it was joined, epoch ms
     */
    public static Pick choose(boolean hasWorld, long worldPlayedAt, List<String> servers, String lastServer, long lastServerAt) {
        int recorded = indexOf(servers, lastServer);
        if (recorded >= 0 && (!hasWorld || lastServerAt > worldPlayedAt)) {
            return Pick.server(recorded);
        }
        if (hasWorld) {
            return Pick.WORLD;
        }
        if (servers != null && !servers.isEmpty()) {
            return Pick.server(servers.size() - 1);
        }
        return Pick.NONE;
    }

    /** Index of an address in the list, ignoring case and surrounding spaces; -1 when absent. */
    static int indexOf(List<String> servers, String address) {
        if (servers == null || address == null || address.isBlank()) {
            return -1;
        }
        String wanted = address.trim().toLowerCase(Locale.ROOT);
        for (int i = 0; i < servers.size(); i++) {
            String s = servers.get(i);
            if (s != null && s.trim().toLowerCase(Locale.ROOT).equals(wanted)) {
                return i;
            }
        }
        return -1;
    }

    /** How long ago {@code then} was at {@code now}; a time in the future counts as now. */
    public static Ago ago(long now, long then) {
        long d = Math.max(0L, now - then);
        if (d < MINUTE) {
            return new Ago(Unit.NOW, 0);
        }
        if (d < HOUR) {
            return new Ago(Unit.MINUTES, d / MINUTE);
        }
        if (d < DAY) {
            return new Ago(Unit.HOURS, d / HOUR);
        }
        if (d < MONTH) {
            return new Ago(Unit.DAYS, d / DAY);
        }
        return new Ago(Unit.DATE, 0);
    }

    /**
     * Plural form of a count: {@code one}, {@code few} or {@code many}. Russian has all three (1 мир, 2 мира,
     * 5 миров, 11 миров, 21 мир); English uses {@code one} and {@code many} only.
     */
    public static String plural(boolean russian, long n) {
        long a = Math.abs(n);
        if (!russian) {
            return a == 1 ? "one" : "many";
        }
        long ten = a % 10;
        long hundred = a % 100;
        if (ten == 1 && hundred != 11) {
            return "one";
        }
        if (ten >= 2 && ten <= 4 && (hundred < 12 || hundred > 14)) {
            return "few";
        }
        return "many";
    }
}
