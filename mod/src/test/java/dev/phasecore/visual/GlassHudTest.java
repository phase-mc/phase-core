package dev.phasecore.visual;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GlassHudTest {
    @Test
    void onlyPlainLineNumbersAreHiddenByItself() {
        assertTrue(GlassHud.lineNumbers(new int[]{5, 4, 3, 2, 1}, 5));
        assertTrue(GlassHud.lineNumbers(new int[]{0, 0, 0}, 3));
        assertFalse(GlassHud.lineNumbers(new int[]{20, 15, 3}, 3), "real scores stay");
        assertFalse(GlassHud.lineNumbers(new int[]{5, 4, 4}, 3));
        assertFalse(GlassHud.lineNumbers(new int[]{7}, 1), "one line is a score, not a numbering");
        assertTrue(GlassHud.lineNumbers(new int[]{3, 2, 99}, 2), "only the shown lines count");
    }

    @Test
    void chatFadesLikeTheGame() {
        assertEquals(1f, GlassHud.lineOpacity(0));
        assertEquals(1f, GlassHud.lineOpacity(180));
        assertEquals(0.25f, GlassHud.lineOpacity(190), 1e-3f);
        assertEquals(0f, GlassHud.lineOpacity(200));
        assertEquals(0f, GlassHud.lineOpacity(5000));
    }
}
