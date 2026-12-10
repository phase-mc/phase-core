package dev.phasecore.ui.settings;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;

/**
 * Live search over settings and key bindings, independent of the game. Every word of the query has to
 * be found in the label or the context (section, page, key name); results that match on the label rank
 * first, label prefixes above word prefixes above plain substrings.
 */
public final class SettingsSearch {
    public static final int NONE = 0;

    private SettingsSearch() {
    }

    /** Lowercase, «ё» as «е», punctuation as spaces, single spaces. */
    public static String normalize(String s) {
        if (s == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(s.length());
        boolean space = true;
        for (int i = 0; i < s.length(); i++) {
            char c = Character.toLowerCase(s.charAt(i));
            if (c == 'ё') {
                c = 'е';
            }
            if (Character.isLetterOrDigit(c)) {
                out.append(c);
                space = false;
            } else if (!space) {
                out.append(' ');
                space = true;
            }
        }
        int end = out.length();
        if (end > 0 && out.charAt(end - 1) == ' ') {
            out.setLength(end - 1);
        }
        return out.toString().toLowerCase(Locale.ROOT);
    }

    /** Relevance of an entry for a query; {@link #NONE} when it does not match. An empty query matches nothing. */
    public static int score(String query, String label, String context) {
        String q = normalize(query);
        if (q.isEmpty()) {
            return NONE;
        }
        String l = normalize(label);
        String all = l + " " + normalize(context);
        int total = 0;
        for (String word : q.split(" ")) {
            int s = wordScore(word, l);
            if (s == NONE) {
                s = all.contains(word) ? 1 : NONE;
            }
            if (s == NONE) {
                return NONE;
            }
            total += s;
        }
        if (l.equals(q)) {
            total += 10;
        } else if (l.startsWith(q)) {
            total += 5;
        }
        return total;
    }

    private static int wordScore(String word, String label) {
        if (label.startsWith(word)) {
            return 4;
        }
        if (label.contains(" " + word)) {
            return 3;
        }
        return label.contains(word) ? 2 : NONE;
    }

    /** Matching entries, best first; ties keep the original order. */
    public static <T> List<T> filter(String query, List<T> entries, Function<T, String> label, Function<T, String> context) {
        record Hit<T>(T entry, int score, int order) {
        }
        List<Hit<T>> hits = new ArrayList<>();
        for (int i = 0; i < entries.size(); i++) {
            T e = entries.get(i);
            int s = score(query, label.apply(e), context.apply(e));
            if (s != NONE) {
                hits.add(new Hit<>(e, s, i));
            }
        }
        hits.sort(Comparator.<Hit<T>>comparingInt(h -> -h.score).thenComparingInt(h -> h.order));
        List<T> out = new ArrayList<>(hits.size());
        for (Hit<T> h : hits) {
            out.add(h.entry);
        }
        return out;
    }
}
