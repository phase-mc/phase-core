package dev.phasecore.ui.render;

/**
 * The code points every shipped Phase face has (Onest, Unbounded and JetBrains Mono, all weights): the
 * intersection of their character maps, so any text the table covers can be set in any family. GlyphsTest
 * checks this table against the cmap of every TTF. Text with other characters (CJK language names, pack
 * descriptions, other mods' key names) is drawn in the vanilla font instead, so the UI never shows boxes.
 */
public final class Glyphs {
    /** Inclusive ranges, sorted. */
    static final int[][] RANGES = {
            {0x20, 0x7E}, {0xA0, 0xA3}, {0xA5, 0xA5}, {0xA7, 0xAB}, {0xAE, 0xB4}, {0xB6, 0x131}, {0x134, 0x17F},
            {0x401, 0x40C}, {0x40E, 0x44F}, {0x451, 0x45C}, {0x45E, 0x45F}, {0x490, 0x491},
            {0x2013, 0x2014}, {0x2018, 0x2019}, {0x201C, 0x201E}, {0x2022, 0x2022}, {0x2026, 0x2026},
            {0x2039, 0x203A}, {0x20BD, 0x20BD}, {0x2116, 0x2116}, {0x2122, 0x2122}, {0x2190, 0x2193},
            {0x2212, 0x2212}
    };

    private Glyphs() {
    }

    public static boolean has(int codePoint) {
        for (int[] r : RANGES) {
            if (codePoint < r[0]) {
                return false;
            }
            if (codePoint <= r[1]) {
                return true;
            }
        }
        return false;
    }

    /** True when the Phase faces can draw every character (thin and narrow spaces are swapped for no-break ones). */
    public static boolean covers(String text) {
        if (text == null) {
            return true;
        }
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            if (!has(cp) && cp != 0x2009 && cp != 0x202F && cp != 0x2007) {
                return false;
            }
            i += Character.charCount(cp);
        }
        return true;
    }

    /** Code points of all ranges, for tests. */
    public static int count() {
        int n = 0;
        for (int[] r : RANGES) {
            n += r[1] - r[0] + 1;
        }
        return n;
    }

    public static int[][] ranges() {
        int[][] copy = new int[RANGES.length][];
        for (int i = 0; i < RANGES.length; i++) {
            copy[i] = RANGES[i].clone();
        }
        return copy;
    }
}
