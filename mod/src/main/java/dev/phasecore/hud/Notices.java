package dev.phasecore.hud;

import dev.phasecore.ui.core.Motion;

/**
 * Short in-game notices: a small queue without allocations per frame. Phase Island shows them when it is on,
 * otherwise the plain {@link HudToast} line does. Events of the Island (totem, win, screenshot) carry a short
 * {@link #meta} line next to the title.
 */
public final class Notices {
    public enum Kind { ON, OFF, INFO, WARN, BLOCKED, TOTEM, KILL, SHOT }

    private static final int CAPACITY = 6;
    private static final Kind[] KINDS = new Kind[CAPACITY];
    private static final String[] TEXTS = new String[CAPACITY];
    private static final String[] METAS = new String[CAPACITY];
    private static final double[] DURATIONS = new double[CAPACITY];
    private static int head;
    private static int size;
    /** When the first notice appeared; negative while it has not been drawn yet. */
    private static double shownAt = -1;
    private static int serial;

    private Notices() {
    }

    public static void show(Kind kind, String text, double millis) {
        show(kind, text, "", millis);
    }

    public static void show(Kind kind, String text, String meta, double millis) {
        boolean toggle = kind == Kind.ON || kind == Kind.OFF;
        if (size > 0 && (toggle && quick(KINDS[head]) || text.equals(TEXTS[head]))) {
            // a quick answer replaces the previous quick answer instead of queueing behind it; the Island stays open
            put(head, kind, text, meta, millis);
            double keep = shownAt < 0 ? -1 : IslandTiming.keepOpen(Motion.millis() - shownAt);
            shownAt = keep < 0 ? -1 : Motion.millis() - keep;
            serial++;
            return;
        }
        int last = (head + size + CAPACITY - 1) % CAPACITY;
        if (size > 1 && kind == KINDS[last] && text.equals(TEXTS[last]) && (meta == null ? "" : meta).equals(METAS[last])) {
            // the same answer already waits: pressing the key again does not make the line longer
            return;
        }
        if (size == CAPACITY) {
            dropFirst();
        }
        put((head + size) % CAPACITY, kind, text, meta, millis);
        size++;
        if (size == 1) {
            serial++;
        }
    }

    private static boolean quick(Kind kind) {
        return kind == Kind.ON || kind == Kind.OFF;
    }

    private static void put(int i, Kind kind, String text, String meta, double millis) {
        KINDS[i] = kind;
        TEXTS[i] = text;
        METAS[i] = meta == null ? "" : meta;
        DURATIONS[i] = millis;
    }

    static void dropFirst() {
        TEXTS[head] = null;
        METAS[head] = null;
        head = (head + 1) % CAPACITY;
        size--;
        shownAt = -1;
        serial++;
    }

    /** Moves the queue on; true while there is a notice to show. Called once per HUD frame. */
    public static boolean update() {
        if (size > 0 && shownAt >= 0 && Motion.millis() - shownAt > DURATIONS[head]) {
            dropFirst();
        }
        if (size == 0) {
            return false;
        }
        if (shownAt < 0) {
            shownAt = Motion.millis();
        }
        return true;
    }

    public static Kind kind() {
        return size == 0 ? Kind.INFO : KINDS[head];
    }

    public static String text() {
        return size == 0 ? "" : TEXTS[head];
    }

    /** The short line next to the title ("2 left", "streak 3"); empty for plain notices. */
    public static String meta() {
        return size == 0 ? "" : METAS[head];
    }

    /** Milliseconds the current notice has been on screen; 0 before it is drawn or when there is none. */
    public static double elapsed() {
        return size == 0 || shownAt < 0 ? 0.0 : Math.max(0.0, Motion.millis() - shownAt);
    }

    /** How long the current notice stays, ms; 0 when there is none. */
    public static double duration() {
        return size == 0 ? 0.0 : DURATIONS[head];
    }

    /** Changes with every new notice, so widgets know when to refresh. */
    public static int serial() {
        return serial;
    }

    public static void clear() {
        while (size > 0) {
            dropFirst();
        }
    }
}
