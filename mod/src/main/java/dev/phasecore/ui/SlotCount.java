package dev.phasecore.ui;

/**
 * Where a stack count goes inside a slot: right and bottom aligned like the game's own count, but always inside the
 * cell, so a two-digit count never spills into the next slot. Pure math in GUI pixels.
 */
public final class SlotCount {
    /** Space between the count and the right and bottom edge of the cell. */
    public static final float INSET = 1f;
    /** Size of a count in HUD text sizes (the cap height of the game's font is 1). */
    public static final float SIZE = 0.75f;

    private SlotCount() {
    }

    /** The count shown on a stack: nothing for a single item. */
    public static String text(int count) {
        return count == 1 ? "" : Integer.toString(count);
    }

    /** Text size that keeps a count of {@code widthAtOne} (its width at size 1) inside the cell, at most {@code max}. */
    public static float fit(float widthAtOne, float cell, float inset, float max) {
        float room = cell - 2f * inset;
        if (widthAtOne <= 0f || room <= 0f) {
            return max;
        }
        return Math.min(max, room / widthAtOne);
    }

    /** Left edge of a count {@code width} wide: right-aligned with the inset, never left of the cell's own inset. */
    public static float x(float cellX, float cell, float width, float inset) {
        return Math.max(cellX + inset, cellX + cell - inset - width);
    }

    /** Top of the capitals of a count {@code capHeight} tall: on the bottom inset, never above the cell's top inset. */
    public static float y(float cellY, float cell, float capHeight, float inset) {
        return Math.max(cellY + inset, cellY + cell - inset - capHeight);
    }
}
