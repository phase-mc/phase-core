package dev.phasecore.ui;

import dev.phasecore.config.ConfigIO;
import dev.phasecore.config.PhaseConfig;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.core.ThemeAccent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;

/** Accent themes: five light accents, stored by id in the mod config, independent of the sky theme. */
class ThemeAccentTest {
    @AfterEach
    void reset() {
        ThemeAccent.set(ThemeAccent.DEFAULT);
    }

    @Test
    void fiveThemesWithTheirColours() {
        assertEquals(5, ThemeAccent.values().length);
        assertEquals(0xFFF2B65A, ThemeAccent.SUN.argb);
        assertEquals(0xFF9AD1FF, ThemeAccent.ICE.argb);
        assertEquals(0xFF7FE0B5, ThemeAccent.MINT.argb);
        assertEquals(0xFFFF8A70, ThemeAccent.CORAL.argb);
        assertEquals(0xFFEDE9E1, ThemeAccent.BONE.argb);
        assertSame(ThemeAccent.SUN, ThemeAccent.DEFAULT);
        assertEquals("phase-core.accent.mint", ThemeAccent.MINT.nameKey());
    }

    @Test
    void currentFollowsTheActiveTheme() {
        assertEquals(Colors.SUN, ThemeAccent.current());
        ThemeAccent.set(ThemeAccent.ICE);
        assertEquals(Colors.ICE, ThemeAccent.current());
        assertSame(ThemeAccent.ICE, ThemeAccent.active());
        ThemeAccent.set(null);
        assertSame(ThemeAccent.SUN, ThemeAccent.active());
    }

    @Test
    void idsRoundTripAndUnknownOnesFallBack() {
        for (ThemeAccent a : ThemeAccent.values()) {
            assertSame(a, ThemeAccent.byId(a.id));
        }
        assertSame(ThemeAccent.SUN, ThemeAccent.byId(null));
        assertSame(ThemeAccent.SUN, ThemeAccent.byId(""));
        assertSame(ThemeAccent.SUN, ThemeAccent.byId("violet"));
        assertSame(ThemeAccent.SUN, ThemeAccent.byId("ICE"));
    }

    @Test
    void configKeepsTheAccentAndReadsOldFiles() {
        assertEquals("sun", new PhaseConfig().accent);
        // a v0.3 file: no accent, the sky theme stays and no longer picks the accent
        PhaseConfig old = ConfigIO.fromJson("{\"schemaVersion\": 6, \"theme\": \"dusk\"}");
        assertNotNull(old);
        assertEquals("dusk", old.theme);
        assertEquals("sun", old.accent);
        PhaseConfig ice = ConfigIO.fromJson("{\"schemaVersion\": 6, \"theme\": \"eclipse\", \"accent\": \"ice\"}");
        assertNotNull(ice);
        assertEquals("ice", ice.accent);
        assertEquals("sun", ConfigIO.fromJson("{\"accent\": \"violet\"}").accent);
        assertEquals("sun", ConfigIO.fromJson("{\"accent\": {\"id\": \"ice\"}}").accent);
        assertEquals("sun", ConfigIO.fromJson("{\"accent\": 3}").accent);
        PhaseConfig coral = new PhaseConfig();
        coral.accent = "coral";
        assertEquals("coral", ConfigIO.fromJson(ConfigIO.toJson(coral)).accent);
    }
}
