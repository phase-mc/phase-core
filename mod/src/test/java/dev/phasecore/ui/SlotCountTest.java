package dev.phasecore.ui;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Stack counts of the container preview: right and bottom aligned like the game's, never out of their cell. */
class SlotCountTest {
    private static final float CELL = 18f;

    @Test
    void aSingleItemHasNoCount() {
        assertEquals("", SlotCount.text(1));
        assertEquals("2", SlotCount.text(2));
        assertEquals("64", SlotCount.text(64));
        assertEquals("0", SlotCount.text(0));
    }

    @Test
    void countsSitInTheRightBottomCorner() {
        float inset = SlotCount.INSET;
        assertEquals(100f + CELL - inset - 9f, SlotCount.x(100f, CELL, 9f, inset), 1e-6f);
        assertEquals(40f + CELL - inset - 5.5f, SlotCount.y(40f, CELL, 5.5f, inset), 1e-6f);
        // like the game: the right edge of the count is the same for every width
        for (float w : new float[]{4f, 9f, 13f}) {
            assertEquals(100f + CELL - inset, SlotCount.x(100f, CELL, w, inset) + w, 1e-6f);
        }
    }

    @Test
    void countsNeverSpillOutOfTheCell() {
        float inset = SlotCount.INSET;
        for (float w = 0f; w <= 40f; w += 0.5f) {
            float x = SlotCount.x(0f, CELL, w, inset);
            assertTrue(x >= inset, "left edge inside at width " + w);
            if (w <= CELL - 2 * inset) {
                assertTrue(x + w <= CELL - inset + 1e-6f, "right edge inside at width " + w);
            }
        }
        assertEquals(inset, SlotCount.y(0f, CELL, 30f, inset), 1e-6f);
    }

    @Test
    void aWideCountIsSetSmallerToFit() {
        float inset = SlotCount.INSET;
        // a two-digit count 10 px wide at size 1 keeps the usual size
        assertEquals(SlotCount.SIZE, SlotCount.fit(10f, CELL, inset, SlotCount.SIZE), 1e-6f);
        // a very wide one shrinks until it fits between the insets
        float size = SlotCount.fit(32f, CELL, inset, SlotCount.SIZE);
        assertEquals((CELL - 2 * inset) / 32f, size, 1e-6f);
        assertTrue(32f * size <= CELL - 2 * inset + 1e-5f);
        assertEquals(SlotCount.SIZE, SlotCount.fit(0f, CELL, inset, SlotCount.SIZE), 1e-6f);
    }
}
