package dev.phasecore.ui;

import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.core.ThemeAccent;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The Regolith palette: values from docs/design-system.md, contrast, no violet, no old names. */
class ColorsTest {
    @Test
    void tokensMatchTheDesignSystem() {
        assertEquals(0xFF0B0B0D, Colors.NIGHT);
        assertEquals(0xFF131315, Colors.SURFACE_1);
        assertEquals(0xFF1A1A1D, Colors.SURFACE_2);
        assertEquals(0xFF232327, Colors.SURFACE_3);
        assertEquals(0xDB0F0F11, Colors.GLASS);
        assertEquals(0x14EDE9E1, Colors.LINE);
        assertEquals(0x29EDE9E1, Colors.LINE_STRONG);
        assertEquals(0xFFEDE9E1, Colors.BONE);
        assertEquals(0xFFA29E96, Colors.DUST);
        assertEquals(0xFF8A867E, Colors.ASH);
        assertEquals(0xFFF2B65A, Colors.SUN);
        assertEquals(0xFFF6C572, Colors.SUN_HOVER);
        assertEquals(0xFF1A1307, Colors.ON_SUN);
        assertEquals(0xFF5FD39A, Colors.OK);
        assertEquals(0xFFFF6B5E, Colors.DANGER);
        assertEquals(0xFFFFB3AB, Colors.DANGER_TEXT);
        assertEquals(0xFF9AD1FF, Colors.ICE);
        assertEquals(0xFF7FE0B5, Colors.MINT);
        assertEquals(0xFFFF8A70, Colors.CORAL);
        assertEquals(0xFFE8A54B, Colors.WARN);
        assertEquals(Colors.SUN_HOVER, Colors.hover(Colors.SUN));
    }

    private static double luminance(int argb) {
        double[] c = {(argb >> 16) & 0xFF, (argb >> 8) & 0xFF, argb & 0xFF};
        for (int i = 0; i < 3; i++) {
            double v = c[i] / 255.0;
            c[i] = v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4);
        }
        return 0.2126 * c[0] + 0.7152 * c[1] + 0.0722 * c[2];
    }

    private static double contrast(int a, int b) {
        double la = luminance(a), lb = luminance(b);
        return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
    }

    @Test
    void textReachesItsContrast() {
        for (ThemeAccent accent : ThemeAccent.values()) {
            assertTrue(contrast(Colors.ON_SUN, accent.argb) >= 7.0, accent + " " + contrast(Colors.ON_SUN, accent.argb));
            assertTrue(contrast(Colors.ON_SUN, accent.hover()) >= 7.0, accent + " hover");
        }
        assertTrue(contrast(Colors.ON_SUN, Colors.SUN) >= 10.0);
        assertTrue(contrast(Colors.DUST, Colors.NIGHT) >= 7.0);
        assertTrue(contrast(Colors.ASH, Colors.SURFACE_1) >= 4.5);
        assertTrue(contrast(Colors.BONE, Colors.SURFACE_3) >= 12.0);
    }

    /** Hue in degrees and saturation of an opaque colour. */
    private static float[] hueSat(int argb) {
        float[] hsb = java.awt.Color.RGBtoHSB((argb >> 16) & 0xFF, (argb >> 8) & 0xFF, argb & 0xFF, null);
        return new float[]{hsb[0] * 360f, hsb[1]};
    }

    private static List<Integer> paletteColours() throws IllegalAccessException {
        List<Integer> all = new ArrayList<>();
        for (Field f : Colors.class.getFields()) {
            if (Modifier.isStatic(f.getModifiers()) && f.getType() == int.class) {
                all.add(f.getInt(null));
            }
        }
        for (int c : Colors.ACCENTS) {
            all.add(c);
        }
        return all;
    }

    @Test
    void thereIsNoVioletInThePalette() throws IllegalAccessException {
        for (int c : paletteColours()) {
            float[] hs = hueSat(c);
            boolean violet = hs[1] > 0.15f && hs[0] >= 250f && hs[0] <= 330f;
            assertTrue(!violet, Colors.toHex(c) + " hue " + hs[0]);
        }
    }

    @Test
    void accentSwatchesAreTheThemesThenOkAndDanger() {
        Set<Integer> seen = new HashSet<>();
        for (int c : Colors.ACCENTS) {
            assertTrue(seen.add(c), "duplicate swatch " + Colors.toHex(c));
        }
        for (ThemeAccent accent : ThemeAccent.values()) {
            assertTrue(seen.contains(accent.argb), accent.id);
        }
        assertTrue(seen.contains(Colors.OK) && seen.contains(Colors.DANGER) && seen.contains(Colors.BONE));
        assertEquals(ThemeAccent.values().length + 2, Colors.ACCENTS.length);
    }

    @Test
    void theOldNamesAreGone() {
        for (String name : new String[]{"SPACE_0", "OBSIDIAN", "SPACE_1", "VEIL_MENU", "VEIL_PAUSE", "PANEL", "PANEL_SOFT", "RAISED",
                "RAISED_HOVER", "POPOVER", "EDGE", "EDGE_STRONG", "EDGE_TOP", "FILL_SOFT", "FILL_HOVER", "TEXT_1", "TEXT_2", "TEXT_3",
                "TEXT_OFF", "BRAND", "BRAND_HOVER", "BRAND_PRESS", "MOON", "FOCUS", "TRACK_OFF", "DANGER_SOFT", "GLOW_BRAND",
                "GLOW_MOON", "PLANET_CORE", "PLANET_EDGE"}) {
            assertThrows(NoSuchFieldException.class, () -> Colors.class.getField(name), name);
        }
        for (Field f : Colors.class.getFields()) {
            assertTrue(!f.isAnnotationPresent(Deprecated.class), f.getName());
        }
    }
}
