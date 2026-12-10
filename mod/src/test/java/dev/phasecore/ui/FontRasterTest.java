package dev.phasecore.ui;

import dev.phasecore.ui.render.FontRaster;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Rasterization rules of the Phase faces (light hinting, whole advances, shaped coverage). */
class FontRasterTest {
    @AfterEach
    void forget() {
        FontRaster.unregister(42L);
    }

    @Test
    void lightAutoHintingReplacesTheNormalTarget() {
        int vanillaMetrics = 0x400008;
        int vanillaRender = 4;
        int metrics = FontRaster.loadFlags(vanillaMetrics);
        int render = FontRaster.loadFlags(vanillaRender);
        assertEquals(FontRaster.LOAD_TARGET_LIGHT, metrics & (0xF << 16));
        assertEquals(metrics & (0xF << 16), render & (0xF << 16), "metrics and bitmap use the same hinting");
        assertEquals(vanillaMetrics & ~(0xF << 16), metrics & vanillaMetrics);
        assertTrue((render & 4) != 0, "still renders the bitmap");
        assertTrue((metrics & FontRaster.LOAD_FORCE_AUTOHINT) != 0);
        assertEquals(FontRaster.loadFlags(metrics), metrics, "idempotent");
    }

    @Test
    void advancesAreWholePixels() {
        assertEquals(7f, FontRaster.advance(7.4f));
        assertEquals(8f, FontRaster.advance(7.6f));
        assertEquals(0f, FontRaster.advance(0.2f));
    }

    @Test
    void coverageSurvivesTheShaderCutoffAndKeepsOrder() {
        assertEquals(0, FontRaster.coverage(0));
        assertEquals(0, FontRaster.coverage(FontRaster.NOISE - 1), "anti-aliasing noise stays empty");
        assertEquals(255, FontRaster.coverage(255));
        int previous = 0;
        for (int raw = 0; raw < 256; raw++) {
            int v = FontRaster.coverage(raw);
            assertTrue(v >= previous, "monotonic at " + raw);
            if (raw >= FontRaster.NOISE) {
                assertTrue(v >= FontRaster.SHADER_CUTOFF, "visible ink is not discarded at " + raw);
                assertTrue(v >= raw, "light text on dark is never thinned at " + raw);
            }
            previous = v;
        }
    }

    @Test
    void onlyRegisteredFacesAreTouched() {
        assertFalse(FontRaster.isPhase(42L));
        FontRaster.register(42L);
        assertTrue(FontRaster.isPhase(42L));
        assertFalse(FontRaster.isPhase(0L));
        FontRaster.unregister(42L);
        assertFalse(FontRaster.isPhase(42L));
    }
}
