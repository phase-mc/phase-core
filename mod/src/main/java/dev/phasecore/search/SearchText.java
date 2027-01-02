package dev.phasecore.search;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** What the search compares: case and ё/е do not matter, and every word of the query has to be found. */
public final class SearchText {
    /** The longest query the field takes. */
    public static final int MAX_LENGTH = 64;
    public static final SearchText EMPTY = new SearchText(List.of());

    /** The same keys of a Russian and an English keyboard. */
    private static final String RU = "йцукенгшщзхъфывапролджэячсмитьбю";
    private static final String EN = "qwertyuiop[]asdfghjkl;'zxcvbnm,.";

    private final List<String> words;

    private SearchText(List<String> words) {
        this.words = words;
    }

    public static SearchText of(String query) {
        if (query == null) {
            return EMPTY;
        }
        String cut = query.length() > MAX_LENGTH ? query.substring(0, MAX_LENGTH) : query;
        List<String> words = new ArrayList<>();
        for (String word : normalize(cut).split("[\\s\\u00A0]+")) {
            if (!word.isEmpty() && !words.contains(word)) {
                words.add(word);
            }
        }
        return words.isEmpty() ? EMPTY : new SearchText(List.copyOf(words));
    }

    /** Lower case with ё as е, char by char: every place in the result is the same place in the text. */
    public static String normalize(String text) {
        char[] chars = text.toCharArray();
        for (int i = 0; i < chars.length; i++) {
            char c = Character.toLowerCase(chars[i]);
            chars[i] = c == 'ё' ? 'е' : c;
        }
        return new String(chars);
    }

    public boolean isEmpty() {
        return words.isEmpty();
    }

    /** Whether a text already passed through {@link #normalize} holds every word. An empty query holds nothing back. */
    public boolean matches(String normalized) {
        for (String word : words) {
            if (!normalized.contains(word)) {
                return false;
            }
        }
        return true;
    }

    /** The places of the words in a normalized text as pairs of start and end, in order and without overlaps. */
    public int[] ranges(String normalized) {
        boolean[] hit = new boolean[normalized.length()];
        for (String word : words) {
            for (int at = normalized.indexOf(word); at >= 0; at = normalized.indexOf(word, at + 1)) {
                Arrays.fill(hit, at, at + word.length(), true);
            }
        }
        int[] out = new int[hit.length + 1];
        int n = 0;
        boolean in = false;
        for (int i = 0; i <= hit.length; i++) {
            boolean now = i < hit.length && hit[i];
            if (now != in) {
                out[n++] = i;
                in = now;
            }
        }
        return Arrays.copyOf(out, n);
    }

    /** A line that ends in a Roman level also answers to the same level in digits: «Sharpness V» to «sharpness 5». */
    public static String withDigits(String line) {
        int space = line.lastIndexOf(' ');
        if (space < 0) {
            return line;
        }
        int level = 0;
        int before = 0;
        for (int i = line.length() - 1; i > space; i--) {
            int value = switch (line.charAt(i)) {
                case 'I' -> 1;
                case 'V' -> 5;
                case 'X' -> 10;
                default -> 0;
            };
            if (value == 0) {
                return line;
            }
            level += value < before ? -value : value;
            before = value;
        }
        return level == 0 ? line : line + " " + level;
    }

    /** The query as the same keys give it in the other keyboard layout: «ghbwtk» is «прицел». */
    public static String otherLayout(String query) {
        StringBuilder out = new StringBuilder();
        for (char c : query.toLowerCase(Locale.ROOT).toCharArray()) {
            int ru = RU.indexOf(c);
            int en = EN.indexOf(c);
            out.append(ru >= 0 ? EN.charAt(ru) : en >= 0 ? RU.charAt(en) : c);
        }
        return out.toString();
    }

    /** Which of the three Russian forms («1 слот», «2 слота», «5 слотов») or the two English ones a number takes. */
    public static String plural(int n, boolean russian) {
        if (!russian) {
            return n == 1 ? "one" : "many";
        }
        int tens = n % 100;
        int ones = n % 10;
        if (ones == 1 && tens != 11) {
            return "one";
        }
        return ones >= 2 && ones <= 4 && (tens < 12 || tens > 14) ? "few" : "many";
    }
}
