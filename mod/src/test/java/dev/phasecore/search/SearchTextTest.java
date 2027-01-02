package dev.phasecore.search;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SearchTextTest {
    private static boolean found(String query, String text) {
        return SearchText.of(query).matches(SearchText.normalize(text));
    }

    @Test
    void caseAndYoDoNotMatter() {
        assertTrue(found("елка", "Ёлка"));
        assertTrue(found("ЁЛКА", "елка"));
        assertTrue(found("Diamond", "diamond SWORD"));
        assertEquals("еж и ежик", SearchText.normalize("Ёж и ЁЖИК"));
        assertEquals("İx".length(), SearchText.normalize("İx").length());
    }

    @Test
    void everyWordMustBeFound() {
        assertTrue(found("меч алмазный", "Алмазный меч\nОстрота V"));
        assertTrue(found("diamond sword", "minecraft:diamond_sword\ndiamond sword"));
        assertTrue(found("diamond_sword", "minecraft:diamond_sword"));
        assertFalse(found("меч железный", "Алмазный меч"));
    }

    @Test
    void anEmptyQueryHoldsNothingBack() {
        assertTrue(SearchText.of("").isEmpty());
        assertTrue(SearchText.of("   ").isEmpty());
        assertTrue(SearchText.of(null).isEmpty());
        assertTrue(found("", "anything"));
        assertArrayEquals(new int[0], SearchText.of(" ").ranges("anything"));
    }

    @Test
    void rangesAreOrderedAndMerged() {
        assertArrayEquals(new int[]{0, 2, 6, 8}, SearchText.of("ёж").ranges(SearchText.normalize("Ёж и, ёж")));
        assertArrayEquals(new int[]{0, 4}, SearchText.of("abc bcd").ranges("abcd"));
        assertArrayEquals(new int[]{0, 3}, SearchText.of("aa").ranges("aaa"));
        assertArrayEquals(new int[]{0, 4}, SearchText.of("ab cd").ranges("abcd"));
        assertArrayEquals(new int[]{1, 3}, SearchText.of("bc").ranges("abc"));
        assertArrayEquals(new int[0], SearchText.of("zz").ranges("abc"));
    }

    @Test
    void longInputIsCut() {
        SearchText query = SearchText.of("a".repeat(SearchText.MAX_LENGTH) + "zzz");
        assertTrue(query.matches("a".repeat(SearchText.MAX_LENGTH)));
        assertTrue(SearchText.of("x ".repeat(10_000)).matches("x"));
    }

    @Test
    void romanLevelsAlsoInDigits() {
        assertEquals("Острота V 5", SearchText.withDigits("Острота V"));
        assertEquals("Sharpness IV 4", SearchText.withDigits("Sharpness IV"));
        assertEquals("Power IX 9", SearchText.withDigits("Power IX"));
        assertEquals("Mending", SearchText.withDigits("Mending"));
        assertEquals("Vitamin Vi", SearchText.withDigits("Vitamin Vi"));
        assertEquals("trailing ", SearchText.withDigits("trailing "));
        assertTrue(found("острота 5", SearchText.withDigits("Острота V")));
    }

    @Test
    void plurals() {
        assertEquals("one", SearchText.plural(1, true));
        assertEquals("few", SearchText.plural(3, true));
        assertEquals("many", SearchText.plural(5, true));
        assertEquals("many", SearchText.plural(11, true));
        assertEquals("many", SearchText.plural(12, true));
        assertEquals("one", SearchText.plural(21, true));
        assertEquals("few", SearchText.plural(104, true));
        assertEquals("one", SearchText.plural(1, false));
        assertEquals("many", SearchText.plural(21, false));
    }

    @Test
    void theFieldStaysOnTheScreen() {
        SearchPlace above = SearchPlace.container(392, 187, 176, 166, 960, 540);
        assertEquals(new SearchPlace(392, 167, 176), above);
        // a double chest in a low window: no room above, so below
        SearchPlace below = SearchPlace.container(72, 10, 176, 222, 320, 260);
        assertEquals(236, below.y());
        // no room either way
        SearchPlace squeezed = SearchPlace.container(72, 9, 176, 222, 320, 240);
        assertEquals(222, squeezed.y());
        SearchPlace narrow = SearchPlace.container(-10, 100, 176, 100, 150, 240);
        assertEquals(new SearchPlace(2, 80, 146), narrow);
        assertEquals(new SearchPlace(2, 508, 220), SearchPlace.chat(960, 540));
        assertTrue(above.holds(392, 167));
        assertFalse(above.holds(392, 183));
    }

    /** The button of the field is always on the screen and never over the field or the container. */
    @Test
    void theButtonOfTheFieldFindsAFreePlace() {
        for (int[] screen : new int[][]{{320, 240}, {427, 240}, {480, 270}, {640, 360}, {960, 540}}) {
            for (int height : new int[]{133, 166, 222}) {
                int left = (screen[0] - 176) / 2;
                int top = (screen[1] - height) / 2;
                SearchPlace field = SearchPlace.container(left, top, 176, height, screen[0], screen[1]);
                SearchPlace more = field.more(110, field.y() < top, screen[0], screen[1]);
                String at = screen[0] + "x" + screen[1] + " " + height + " " + more;
                assertTrue(more.x() >= 0 && more.y() >= 0 && more.y() + SearchPlace.HEIGHT <= screen[1], at);
                boolean apart = more.y() + SearchPlace.HEIGHT <= field.y() || more.y() >= field.y() + SearchPlace.HEIGHT
                        || more.x() >= field.x() + field.width() || more.x() + more.width() <= field.x();
                assertTrue(screen[0] < 400 || apart && more.x() + more.width() <= screen[0], at);
            }
        }
    }
}
