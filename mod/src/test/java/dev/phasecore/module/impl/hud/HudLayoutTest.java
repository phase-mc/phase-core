package dev.phasecore.module.impl.hud;

import dev.phasecore.config.HudPosition;
import dev.phasecore.visual.TargetHud;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The default HUD at the automatic GUI scale of 1920×1080 and 1280×720: the left column (FPS, ping, sprint,
 * coordinates with direction and biome, two effects, the target card) stands without overlaps, the CPS sits over the
 * keystrokes, and the item counter never runs into the hotbar, the offhand slot or the bars over them at any usual
 * GUI scale.
 */
class HudLayoutTest {
    /** GUI sizes at the automatic GUI scale: 1920×1080 at 4, 1280×720 at 3. */
    private static final int[][] SCREENS = {{480, 270}, {426, 240}};
    private static final int PILL = 16;

    private static int top(HudPosition p, int sh, float h) {
        return p.resolveY(sh, Math.round(h));
    }

    private static int bottom(HudPosition p, int sh, float h) {
        return top(p, sh, h) + Math.round(h);
    }

    @Test
    void theLeftColumnFitsWithTwoEffectsAndATarget() {
        for (int[] s : SCREENS) {
            int sh = s[1];
            String at = " at " + s[0] + "×" + sh;
            assertTrue(bottom(FpsModule.PLACE, sh, PILL) <= top(PingModule.PLACE, sh, PILL), "fps / ping" + at);
            assertTrue(bottom(PingModule.PLACE, sh, PILL) <= top(SprintStatusModule.PLACE, sh, PILL), "ping / sprint" + at);
            assertTrue(bottom(SprintStatusModule.PLACE, sh, PILL) <= top(CoordinatesModule.PLACE, sh, CoordinatesModule.height(2)),
                    "sprint / coordinates" + at);
            float coordinates = CoordinatesModule.PLACE.oy + CoordinatesModule.height(2);
            float withDeath = CoordinatesModule.PLACE.oy + CoordinatesModule.height(3);
            int effects = top(PotionModule.PLACE, sh, PotionModule.height(2));
            assertTrue(withDeath <= effects, "coordinates with the way to the last death / two effects" + at);
            assertTrue(coordinates + 8 <= effects, "a clear gap over the effects" + at);
            HudPosition card = new HudPosition(0.5f, 0.5f, TargetHud.DEFAULT_OX, TargetHud.DEFAULT_OY);
            assertTrue(bottom(PotionModule.PLACE, sh, PotionModule.height(2)) + 2 <= top(card, sh, TargetHud.H),
                    "two effects / target card" + at);
            assertTrue(bottom(PotionModule.PLACE, sh, PotionModule.height(1)) <= top(card, sh, TargetHud.H),
                    "one effect / target card" + at);
        }
    }

    /** Window sizes and the GUI scales players use on them; 0 is the automatic scale. */
    private static final int[][] WINDOWS = {{1280, 720, 0}, {1280, 720, 1}, {1280, 720, 2}, {1280, 720, 3},
            {1920, 1080, 0}, {1920, 1080, 1}, {1920, 1080, 2}, {1920, 1080, 3}, {1920, 1080, 4}};
    /** An upper bound for one mono digit at the HUD size (JetBrains Mono advances 0.6 em, the em is 9.9). */
    private static final float DIGIT = 6.2f;

    /** The game's own rule: the largest scale that leaves at least 320×240. */
    private static int autoScale(int w, int h) {
        int s = 1;
        while (w / (s + 1) >= 320 && h / (s + 1) >= 240) {
            s++;
        }
        return s;
    }

    private static int scaled(int size, int scale) {
        return (int) Math.ceil(size / (double) scale);
    }

    private static boolean intersects(float x, float y, float w, float h, float x2, float y2, float w2, float h2) {
        return x < x2 + w2 && x2 < x + w && y < y2 + h2 && y2 < y + h;
    }

    @Test
    void theItemCounterNeverRunsIntoTheHotbar() {
        for (int[] win : WINDOWS) {
            int scale = win[2] == 0 ? autoScale(win[0], win[1]) : win[2];
            int sw = scaled(win[0], scale);
            int sh = scaled(win[1], scale);
            String at = " at " + win[0] + "×" + win[1] + " scale " + scale + " (" + sw + "×" + sh + ")";
            for (int count = 1; count <= 8; count++) {
                for (int digits = 1; digits <= 4; digits++) {
                    float cell = 16 + 3 + digits * DIGIT;
                    int columns = ItemCounterModule.columns(count, cell, ItemCounterModule.room(sw, 1f));
                    int lines = (count + columns - 1) / columns;
                    int w = Math.round(ItemCounterModule.width(columns, cell));
                    int h = Math.round(ItemCounterModule.height(lines));
                    int x = ItemCounterModule.PLACE.resolveX(sw, w);
                    int y = ItemCounterModule.PLACE.resolveY(sh, h);
                    String what = count + " items of " + digits + " digits" + at;
                    // the hotbar with an offhand slot on either side, and the health, armour and food rows over it
                    assertTrue(!intersects(x, y, w, h, sw / 2f - 120, sh - 23, 240, 23), "hotbar and offhand, " + what);
                    assertTrue(!intersects(x, y, w, h, sw / 2f - 91, sh - 49, 182, 26), "bars over the hotbar, " + what);
                    assertTrue(y >= 0, "on the screen, " + what);
                }
            }
            // the usual four (totems, golden apples, pearls, arrows) stay clear of the target card too
            float cell = 16 + 3 + 2 * DIGIT;
            int columns = ItemCounterModule.columns(4, cell, ItemCounterModule.room(sw, 1f));
            int h = Math.round(ItemCounterModule.height((4 + columns - 1) / columns));
            HudPosition card = new HudPosition(0.5f, 0.5f, TargetHud.DEFAULT_OX, TargetHud.DEFAULT_OY);
            assertTrue(bottom(card, sh, TargetHud.H) <= ItemCounterModule.PLACE.resolveY(sh, h), "target card / counter" + at);
        }
    }

    @Test
    void aWideScreenKeepsOneRow() {
        float cell = 16 + 3 + 2 * DIGIT;
        assertEquals(4, ItemCounterModule.columns(4, cell, ItemCounterModule.room(960, 1f)), "1920×1080 at scale 2");
        assertEquals(2, ItemCounterModule.columns(4, cell, ItemCounterModule.room(427, 1f)), "1280×720 at scale 3");
        assertEquals(1, ItemCounterModule.columns(4, cell, 0f), "never less than one");
    }

    @Test
    void theCpsSitsOverTheKeystrokes() {
        for (int[] s : SCREENS) {
            int sh = s[1];
            float keys = KeystrokesModule.height(true, true);
            assertTrue(bottom(CpsModule.PLACE, sh, PILL) + 2 <= top(KeystrokesModule.PLACE, sh, keys), "cps / keys at " + sh);
            assertTrue(CpsModule.PLACE.ax == 1f && CpsModule.PLACE.ox == KeystrokesModule.PLACE.ox, "right edges together");
            assertTrue(bottom(ReachModule.PLACE, sh, PILL) + 2 <= top(CpsModule.PLACE, sh, PILL), "reach / cps at " + sh);
            assertTrue(bottom(ComboModule.PLACE, sh, PILL) + 2 <= top(ReachModule.PLACE, sh, PILL), "combo / reach at " + sh);
            assertTrue(bottom(ClockModule.PLACE, sh, PILL) + 2 <= top(SpeedModule.PLACE, sh, PILL), "clock / speed at " + sh);
            assertTrue(bottom(SpeedModule.PLACE, sh, PILL) < top(ComboModule.PLACE, sh, PILL), "speed / combo at " + sh);
        }
    }
}
