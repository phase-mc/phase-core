package dev.phasecore.ui.render;

import net.minecraft.network.chat.Component;

/**
 * Styled texts and their widths for strings drawn again and again (HUD, screens), so a repeated draw
 * allocates nothing of its own. A fixed two-way table: rare strings push each other out, it never grows.
 * Render thread only.
 */
final class TextCache {
    static final class Entry {
        String text;
        int font;
        /** Whether the Phase faces have every character. */
        boolean covered;
        Component styled;
        /** Width in font pixels; negative until measured. */
        int width = -1;
        private int used;
    }

    private static final int SIZE = 1024;

    private final Entry[] entries = new Entry[SIZE];
    private int clock;

    /** The entry of a string in a font variant; a new one has no styled text and no width yet. */
    Entry get(String text, int font) {
        int hash = text.hashCode() * 31 + font;
        int slot = (hash ^ (hash >>> 15)) & (SIZE - 2);
        int now = ++clock;
        Entry a = entries[slot];
        if (a != null && a.font == font && a.text.equals(text)) {
            a.used = now;
            return a;
        }
        Entry b = entries[slot + 1];
        if (b != null && b.font == font && b.text.equals(text)) {
            b.used = now;
            return b;
        }
        Entry fresh = new Entry();
        fresh.text = text;
        fresh.font = font;
        fresh.covered = Glyphs.covers(text);
        fresh.used = now;
        boolean first = a == null || b != null && a.used - b.used < 0;
        entries[first ? slot : slot + 1] = fresh;
        return fresh;
    }

    void clear() {
        java.util.Arrays.fill(entries, null);
    }
}
