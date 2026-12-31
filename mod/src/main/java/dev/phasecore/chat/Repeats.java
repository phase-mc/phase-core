package dev.phasecore.chat;

import java.util.List;
import java.util.function.Predicate;

/** The rules for the same message coming again. */
public final class Repeats {
    /** The game keeps this many messages and lines; the longer history keeps {@link #LONG}. */
    public static final int VANILLA = 100;
    public static final int LONG = 1000;

    private Repeats() {
    }

    /** Whether a new message only repeats the one before it. Blank ones stay apart: servers clear the chat with them. */
    public static boolean same(String before, String now) {
        return !now.isBlank() && now.equals(before);
    }

    /** How many lines at the start of the list, newest first, belong to the newest message. */
    public static <T> int newestLines(List<T> lines, Predicate<T> endsMessage) {
        if (lines.isEmpty() || !endsMessage.test(lines.get(0))) {
            return 0;
        }
        int n = 1;
        while (n < lines.size() && !endsMessage.test(lines.get(n))) {
            n++;
        }
        return n;
    }
}
