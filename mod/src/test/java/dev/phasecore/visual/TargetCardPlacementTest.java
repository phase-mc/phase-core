package dev.phasecore.visual;

import dev.phasecore.config.HudPosition;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The default place of the target card: left of the crosshair and below it, so the first-person hand and the held
 * sword (right of the centre) never cover it, and above the armour and health rows, at 1080p and at 720p.
 */
class TargetCardPlacementTest {
    /** GUI sizes at the automatic GUI scale: 1920×1080 at 4, 1280×720 at 3. */
    private static final int[][] SCREENS = {{480, 270}, {426, 240}};
    /** Top of the armour row over the hotbar, from the bottom of the screen. */
    private static final int ARMOUR_ROW = 49;

    @Test
    void theCardStaysLeftOfTheSwordAndAboveTheBars() {
        HudPosition p = new HudPosition(0.5f, 0.5f, TargetHud.DEFAULT_OX, TargetHud.DEFAULT_OY);
        int h = Math.round(TargetHud.H);
        for (int[] s : SCREENS) {
            int sw = s[0];
            int sh = s[1];
            for (int w = 98; w <= Math.round(TargetHud.MAX_W); w += 2) {
                int x = p.resolveX(sw, w);
                int y = p.resolveY(sh, h);
                assertTrue(x >= 0, "inside the screen at " + sw + " for width " + w);
                assertTrue(x + w <= sw / 2 - 12, "right edge left of the crosshair at " + sw + " for width " + w);
                assertTrue(y > sh / 2 + 8, "below the crosshair at " + sh);
                assertTrue(y + h < sh - ARMOUR_ROW, "above the armour row at " + sh);
            }
        }
    }
}
