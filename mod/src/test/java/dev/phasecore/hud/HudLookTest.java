package dev.phasecore.hud;

import dev.phasecore.ui.core.Colors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The three looks of the HUD: choice by id, fills from docs/design-system.md, shadows and shapes. */
class HudLookTest {
    @AfterEach
    void reset() {
        HudLook.set(HudLook.DEFAULT);
    }

    @Test
    void looksAreChosenByIdWithThePlateAsDefault() {
        assertSame(HudLook.PLATE, HudLook.DEFAULT);
        assertSame(HudLook.GLASS, HudLook.byId("glass"));
        assertSame(HudLook.LINE, HudLook.byId("line"));
        assertSame(HudLook.PLATE, HudLook.byId("plate"));
        assertSame(HudLook.DEFAULT, HudLook.byId("neon"));
        assertSame(HudLook.DEFAULT, HudLook.byId(null));
        assertTrue(HudLook.known("line"));
        assertFalse(HudLook.known("Line"));
        assertFalse(HudLook.known(null));
        HudLook.set(HudLook.GLASS);
        assertSame(HudLook.GLASS, HudLook.active());
        HudLook.set(null);
        assertSame(HudLook.DEFAULT, HudLook.active());
        assertEquals("phase-core.hud.look.glass", HudLook.GLASS.nameKey());
    }

    @Test
    void fillsFollowTheDesignAtTheDefaultDensity() {
        float base = HudLook.BASE_DENSITY;
        assertEquals(Colors.withAlpha(Colors.NIGHT, 0.74f), HudLook.PLATE.fill(base));
        assertEquals(Colors.withAlpha(Colors.BONE, 0.12f), HudLook.GLASS.fill(base));
        assertEquals(0, HudLook.LINE.fill(base), "the line has no fill");
        assertEquals(Math.round(0.74f * 255f), Colors.alpha(HudLook.PLATE.fill(base)));
        assertEquals(Math.round(0.12f * 255f), Colors.alpha(HudLook.GLASS.fill(base)));
    }

    @Test
    void densityScalesTheFill() {
        assertEquals(Math.round(0.74f * 0.5f * 255f), Colors.alpha(HudLook.PLATE.fill(HudLook.BASE_DENSITY / 2f)));
        assertEquals(Math.round(0.925f * 255f), Colors.alpha(HudLook.PLATE.fill(1f)));
        assertEquals(0, Colors.alpha(HudLook.PLATE.fill(0f)));
        assertEquals(0, Colors.alpha(HudLook.GLASS.fill(Float.NaN)));
        assertEquals(1f, HudLook.LINE.barAlpha(1f), 1e-6f);
        assertEquals(0.5f, HudLook.LINE.barAlpha(0.4f), 1e-6f);
        assertEquals(0f, HudLook.PLATE.barAlpha(1f), 1e-6f);
    }

    @Test
    void textGetsAShadowWhereTheWorldShowsThrough() {
        assertFalse(HudLook.PLATE.textShadow(true));
        assertTrue(HudLook.GLASS.textShadow(true));
        assertTrue(HudLook.LINE.textShadow(true));
        for (HudLook look : HudLook.values()) {
            assertTrue(look.textShadow(false), look + " without a plate");
        }
    }

    @Test
    void shapesOfTheLooks() {
        assertTrue(HudLook.GLASS.rim());
        assertFalse(HudLook.PLATE.rim());
        assertFalse(HudLook.LINE.rim());
        assertEquals(HudLook.RADIUS, HudLook.PLATE.radius(false), 1e-6f);
        assertEquals(HudLook.CARD_RADIUS, HudLook.GLASS.radius(true), 1e-6f);
        assertEquals(0f, HudLook.LINE.radius(true), 1e-6f);
        // 6–8 px: 8 at GUI scale 4 (1080p), 6 at GUI scale 3 (720p)
        assertEquals(8f, HudLook.RADIUS * 4f, 1e-6f);
        assertEquals(6f, HudLook.RADIUS * 3f, 1e-6f);
        assertEquals(2, HudLook.BAR_PX);
    }
}
