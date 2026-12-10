package dev.phasecore.ui;

import dev.phasecore.ui.render.FontTiers;
import dev.phasecore.ui.render.FontTiers.Family;
import dev.phasecore.ui.render.FontTiers.Weight;
import dev.phasecore.ui.render.Txt;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FontTiersTest {
    private static boolean onClasspath(String path) {
        return FontTiersTest.class.getResource("/assets/phase-core/font/" + path) != null;
    }

    @Test
    void everyTierHasAGeneratedDefinitionAndNoOthers() {
        for (Family family : Family.values()) {
            for (Weight weight : Weight.values()) {
                for (int px = 1; px <= 200; px++) {
                    assertEquals(FontTiers.shipped(family, weight, px),
                            onClasspath(FontTiers.path(family, weight, px) + ".json"), family + " " + weight + " " + px);
                }
            }
        }
    }

    @Test
    void sizeRuleKeepsSmallSizesDenseAndLargeOnesSparse() {
        for (int px = FontTiers.MIN; px <= 24; px++) {
            assertTrue(FontTiers.shipped(Family.TEXT, Weight.REGULAR, px), "every small size " + px);
        }
        assertTrue(FontTiers.shipped(Family.TEXT, Weight.REGULAR, 26));
        assertFalse(FontTiers.shipped(Family.TEXT, Weight.REGULAR, 25));
        assertTrue(FontTiers.shipped(Family.DISPLAY, Weight.SEMIBOLD, 52));
        assertFalse(FontTiers.shipped(Family.DISPLAY, Weight.SEMIBOLD, 50));
        assertFalse(FontTiers.shipped(Family.TEXT, Weight.REGULAR, 5));
        assertFalse(FontTiers.shipped(Family.TEXT, Weight.REGULAR, 68));
        assertTrue(FontTiers.shipped(Family.DISPLAY, Weight.BOLD, 128));
        assertEquals(FontTiers.MAX, Family.DISPLAY.max(Weight.SEMIBOLD));
    }

    @Test
    void familiesShipTheirWeightsAndMapTheOthers() {
        assertTrue(Family.TEXT.has(Weight.REGULAR) && Family.TEXT.has(Weight.BOLD));
        assertFalse(Family.DISPLAY.has(Weight.REGULAR));
        assertFalse(Family.MONO.has(Weight.BOLD));
        assertEquals(Weight.MEDIUM, Family.DISPLAY.weight(Weight.REGULAR));
        assertEquals(Weight.SEMIBOLD, Family.MONO.weight(Weight.BOLD));
        assertEquals(Weight.SEMIBOLD, Family.DISPLAY.weight(Weight.SEMIBOLD));
        for (Family family : Family.values()) {
            for (Weight weight : Weight.values()) {
                assertTrue(family.has(family.weight(weight)), family + " " + weight);
            }
        }
    }

    @Test
    void capHeightsMatchTheFontFilesAndLineUp() {
        assertEquals(0.707f, Family.TEXT.cap, 1e-4f);
        assertEquals(0.750f, Family.DISPLAY.cap, 1e-4f);
        assertEquals(0.730f, Family.MONO.cap, 1e-4f);
        for (Family family : Family.values()) {
            // the same relative size gives the same cap height in every family
            assertEquals(Family.TEXT.cap, family.cap * family.emScale(), 1e-5f, family.name());
        }
        // body text at 1080p: 14 px Onest and the nearest mono size share a 10 px cap height
        int text = FontTiers.nearest(Family.TEXT, Weight.REGULAR, 14f);
        int mono = FontTiers.nearest(Family.MONO, Weight.MEDIUM, 14f * Family.MONO.emScale());
        assertEquals(Math.round(Family.TEXT.cap * text), Math.round(Family.MONO.cap * mono));
    }

    @Test
    void fontFilesExistAndInterIsNotShipped() {
        for (Family family : Family.values()) {
            for (Weight weight : Weight.values()) {
                if (family.has(weight)) {
                    String file = family.fontFile(weight);
                    assertTrue(file.startsWith("phase-core:"), file);
                    assertTrue(onClasspath(file.substring("phase-core:".length())), file);
                }
            }
            assertTrue(onClasspath(family.file + "/ofl.txt"), family + " licence");
        }
        assertEquals("phase-core:onest/onest-semibold.ttf", Family.TEXT.fontFile(Weight.SEMIBOLD));
        assertEquals("ui/mono/medium_14", FontTiers.path(Family.MONO, Weight.MEDIUM, 14));
        assertFalse(onClasspath("inter/inter-regular.ttf"));
        assertFalse(onClasspath("ui/regular_14.json"));
        assertNull(FontTiersTest.class.getResource("/assets/phase-core/font/ui/text/regular_50.json"));
    }

    @Test
    void nearestPicksAShippedSize() {
        for (Family family : Family.values()) {
            for (Weight weight : Weight.values()) {
                if (!family.has(weight)) {
                    continue;
                }
                for (float px = 0f; px < 160f; px += 0.37f) {
                    int n = FontTiers.nearest(family, weight, px);
                    assertTrue(FontTiers.shipped(family, weight, n), family + " " + weight + " " + px + " -> " + n);
                    float want = Math.max(FontTiers.MIN, Math.min(family.max(weight), px));
                    assertTrue(Math.abs(n - want) <= 2.01f, family + " " + weight + " " + px + " -> " + n);
                }
            }
        }
        assertEquals(14, FontTiers.nearest(Family.TEXT, Weight.REGULAR, 14.2f));
        assertEquals(64, FontTiers.nearest(Family.DISPLAY, Weight.BOLD, 63f));
        assertEquals(64, FontTiers.nearest(Family.TEXT, Weight.BOLD, 90f));
    }

    @Test
    void scaleFollowsSystemScalingAndFitsSmallWindows() {
        assertEquals(2f, UiScale.pixelsPerUnit(1920, 1080, 1f));
        assertEquals(2f, UiScale.pixelsPerUnit(1280, 720, 1f));
        assertEquals(3f, UiScale.pixelsPerUnit(3840, 2160, 1.5f));
        assertEquals(2.5f, UiScale.pixelsPerUnit(2560, 1440, 1.25f));
        assertEquals(1.5f, UiScale.pixelsPerUnit(1000, 600, 1f));
        assertEquals(1f, UiScale.pixelsPerUnit(400, 300, 1f));
        // the canvas never gets smaller than 640x360 units unless the window itself is
        float p = UiScale.pixelsPerUnit(1366, 768, 1.25f);
        assertTrue(1366 / p >= 640 && 768 / p >= 360);
        // explicit user scale multipliers quantize cleanly and still obey minimum canvas size
        assertEquals(1.75f, UiScale.pixelsPerUnit(1920, 1080, 1f, 0.875f));
        assertEquals(2f, UiScale.pixelsPerUnit(1920, 1080, 1f, 1.0f));
        assertEquals(2.5f, UiScale.pixelsPerUnit(1920, 1080, 1f, 1.25f));
        assertEquals(2f, UiScale.pixelsPerUnit(1280, 720, 1f, 1.25f));
    }

    @Test
    void textMatrixSnapsToWholePhysicalPixelsAtWindowedResolutions() {
        int[][] sizes = {{1920, 1080}, {1920, 1009}, {1600, 900}, {1280, 720}, {1366, 768}};
        double[] guis = {1.0, 2.0, 3.0, 4.0};
        for (int[] wh : sizes) {
            int fbW = wh[0];
            int fbH = wh[1];
            for (double gui : guis) {
                double[] t = UiScale.physicalPixelTransform(fbW, fbH, gui);
                float pixels = UiScale.pixelsPerUnit(fbW, fbH, 1f);
                Matrix4f parent = new Matrix4f()
                        .translate(0.37f, 1.29f, 400f)
                        .scale((float) (pixels * t[0]) * 0.98f, (float) (pixels * t[1]) * 0.98f, 1f);
                Matrix4f out = new Matrix4f();
                Txt.snapTextMatrix(parent, 123.33f, 77.61f, 2, 1f, fbW, fbH, gui, out);

                double scaleX = out.m00() * t[2];
                double scaleY = out.m11() * t[3];
                double physX = out.m30() * t[2];
                double physY = out.m31() * t[3];
                assertEquals(1.0, scaleX, 1e-4, fbW + "x" + fbH + " gui=" + gui);
                assertEquals(1.0, scaleY, 1e-4, fbW + "x" + fbH + " gui=" + gui);
                assertEquals(Math.rint(physX), physX, 1e-3, "physX not integer: " + physX);
                assertEquals(Math.rint(physY), physY, 1e-3, "physY not integer: " + physY);
                assertEquals(400f, out.m32(), 1e-5f);
            }
        }
    }
}
