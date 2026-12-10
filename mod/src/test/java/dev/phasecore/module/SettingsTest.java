package dev.phasecore.module;

import com.google.gson.JsonPrimitive;
import dev.phasecore.module.setting.ChoiceSetting;
import dev.phasecore.module.setting.ColorSetting;
import dev.phasecore.module.setting.FloatSetting;
import dev.phasecore.module.setting.KeySetting;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.core.ThemeAccent;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SettingsTest {
    @Test
    void floatClampsAndSnapsToStep() {
        FloatSetting f = new FloatSetting("zoom_factor", 4f, 2f, 10f, 0.5f, FloatSetting.Format.MULTIPLIER);
        f.set(99f);
        assertEquals(10f, f.value());
        f.set(3.3f);
        assertEquals(3.5f, f.value());
        f.set(Float.NaN);
        assertEquals(3.5f, f.value());
        f.fromJson(new JsonPrimitive("not a number"));
        assertEquals(3.5f, f.value());
        f.setFraction(0f);
        assertEquals(2f, f.value());
        assertEquals("2×", f.display());
    }

    @Test
    void timeOfDayLabels() {
        assertEquals("06:00", FloatSetting.timeOfDay(0));
        assertEquals("12:00", FloatSetting.timeOfDay(6000));
        assertEquals("00:00", FloatSetting.timeOfDay(18000));
        assertEquals("18:36", FloatSetting.timeOfDay(12600));
    }

    @Test
    void colorParsesHexAndKeepsOpaque() {
        ColorSetting c = new ColorSetting("accent", Colors.SUN);
        c.fromJson(new JsonPrimitive("#10B981"));
        assertEquals(0xFF10B981, c.argb());
        c.fromJson(new JsonPrimitive("#zzz"));
        assertEquals(0xFF10B981, c.argb());
        c.set(0x0038BDF8);
        assertEquals(0xFF38BDF8, c.argb());
        assertEquals("#FF38BDF8", c.toJson().getAsString());
    }

    @Test
    void choiceRejectsUnknownOptions() {
        ChoiceSetting c = new ChoiceSetting("layout", "vertical", "vertical", "horizontal");
        c.fromJson(new JsonPrimitive("diagonal"));
        assertTrue(c.is("vertical"));
        c.set("horizontal");
        assertTrue(c.is("horizontal"));
        assertThrows(IllegalArgumentException.class, () -> new ChoiceSetting("x", "a", "b"));
    }

    @Test
    void keyAcceptsOnlyRealKeys() {
        KeySetting k = new KeySetting("toggle_key", KeySetting.NONE);
        k.set(71);
        assertEquals(71, k.key());
        k.set(5000);
        assertEquals(KeySetting.NONE, k.key());
        k.fromJson(new JsonPrimitive(65));
        assertEquals(65, k.key());
    }

    @Test
    void overlayColourMatchesVanillaRed() {
        // vanilla hurt tint: red, 70% of the original colour kept
        int red = Colors.overlayAbgr(0xFFFF0000, 0.3f);
        assertEquals(0x0000FF, red & 0xFFFFFF);
        assertEquals(0xB2, red >>> 24, 1);
        assertEquals(0x00FF0000 | (255 << 24), Colors.overlayAbgr(0xFF0000FF, 0f));
    }

    @Test
    void themedColorFollowsTheAccentTheme() {
        ColorSetting c = ColorSetting.themed("c", Colors.SUN);
        assertEquals(Colors.SUN, c.argb());
        c.fromJson(new JsonPrimitive("theme"));
        ThemeAccent.set(ThemeAccent.MINT);
        assertEquals(Colors.MINT, c.argb());
        ThemeAccent.set(ThemeAccent.SUN);
        assertEquals(Colors.SUN, c.argb());
        assertEquals("theme", c.toJson().getAsString());
        c.set(Colors.OK);
        assertEquals(Colors.OK, c.argb());
        // a plain colour setting does not know the word and keeps its value
        ColorSetting plain = new ColorSetting("p", Colors.OK);
        plain.fromJson(new JsonPrimitive("theme"));
        assertEquals(Colors.OK, plain.argb());
    }

    @Test
    void floatFormatsAreShort() {
        assertEquals("2", display(2f, FloatSetting.Format.NUMBER));
        assertEquals("2.5", display(2.5f, FloatSetting.Format.NUMBER));
        assertEquals("+0.25", display(0.25f, FloatSetting.Format.SIGNED));
        assertEquals("\u22121", display(-1f, FloatSetting.Format.SIGNED));
        assertEquals("0", display(0f, FloatSetting.Format.SIGNED));
        assertEquals("\u221215\u00B0", display(-15f, FloatSetting.Format.DEGREES));
    }

    private static String display(float value, FloatSetting.Format format) {
        return new FloatSetting("f", value, -20f, 20f, 0.05f, format).display();
    }
}
