package dev.phasecore.ui.render;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The panel's lower edge that the body of its shadow is joined to. */
class ShadowEdgeTest {
    @Test
    void followsTheRoundedCorners() {
        assertEquals(120f, Gfx.bottomEdge(60f, 10f, 20f, 100f, 100f, 11f), 1e-3f);
        assertEquals(120f, Gfx.bottomEdge(21f, 10f, 20f, 100f, 100f, 11f), 1e-3f);
        assertEquals(109f, Gfx.bottomEdge(10f, 10f, 20f, 100f, 100f, 11f), 1e-3f);
        assertEquals(109f, Gfx.bottomEdge(110f, 10f, 20f, 100f, 100f, 11f), 1e-3f);
        float half = 109f + (float) Math.sqrt(11 * 11 - 5 * 5);
        assertEquals(half, Gfx.bottomEdge(16f, 10f, 20f, 100f, 100f, 11f), 1e-3f);
        assertEquals(half, Gfx.bottomEdge(104f, 10f, 20f, 100f, 100f, 11f), 1e-3f);
    }

    @Test
    void sharpCornersAndOversizedRadius() {
        assertEquals(120f, Gfx.bottomEdge(10f, 10f, 20f, 100f, 100f, 0f), 1e-3f);
        assertEquals(30f, Gfx.bottomEdge(10f, 10f, 20f, 100f, 20f, 50f), 1e-3f);
    }
}
