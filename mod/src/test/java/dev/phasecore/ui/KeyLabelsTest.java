package dev.phasecore.ui;

import dev.phasecore.PhaseKeys;
import dev.phasecore.config.ConfigIO;
import dev.phasecore.config.PhaseConfig;
import dev.phasecore.ui.render.Glyphs;
import dev.phasecore.ui.settings.BindConflicts;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.lwjgl.glfw.GLFW;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KeyLabelsTest {
    record Entry(String id, String key) {
    }

    @Test
    void physicalLettersAlwaysMapToLatinRegardlessOfRussianLayout() {
        String[][] pairs = {
                {"key.keyboard.w", "W", "Ц"},
                {"key.keyboard.a", "A", "Ф"},
                {"key.keyboard.s", "S", "Ы"},
                {"key.keyboard.d", "D", "В"},
                {"key.keyboard.q", "Q", "Й"},
                {"key.keyboard.e", "E", "У"},
                {"key.keyboard.c", "C", "С"},
                {"key.keyboard.r", "R", "К"},
                {"key.keyboard.f", "F", "А"},
                {"key.keyboard.z", "Z", "Я"}
        };
        for (String[] p : pairs) {
            assertEquals(p[1], KeyLabels.latinForTranslationKey(p[0]));
            // Even if OS layout localized text is Cyrillic, Keystrokes and Controls get Latin.
            assertEquals(p[1], KeyLabels.keystroke(p[0], p[2]));
            assertTrue(Glyphs.covers(p[1]));
        }
        for (char c = 'a'; c <= 'z'; c++) {
            String expected = String.valueOf((char) (c - 'a' + 'A'));
            assertEquals(expected, KeyLabels.latinForTranslationKey("key.keyboard." + c));
            assertEquals(expected, KeyLabels.latinForKeyCode(GLFW.GLFW_KEY_A + (c - 'a')));
        }
    }

    @Test
    void digitsPunctuationArrowsAndSpecialKeysUseCompactLabels() {
        assertEquals("1", KeyLabels.latinForTranslationKey("key.keyboard.1"));
        assertEquals("F5", KeyLabels.latinForTranslationKey("key.keyboard.f5"));
        assertEquals("[", KeyLabels.latinForTranslationKey("key.keyboard.left.bracket"));
        assertEquals(";", KeyLabels.latinForTranslationKey("key.keyboard.semicolon"));
        assertEquals("`", KeyLabels.latinForTranslationKey("key.keyboard.grave.accent"));
        assertNull(KeyLabels.latinForTranslationKey("key.keyboard.space"));
        assertNull(KeyLabels.latinForTranslationKey("key.mouse.left"));
        assertNull(KeyLabels.latinForTranslationKey(KeyLabels.UNBOUND));

        assertEquals("↑", KeyLabels.keystroke("key.keyboard.up", "Up Arrow"));
        assertEquals("↓", KeyLabels.keystroke("key.keyboard.down", "Down Arrow"));
        assertEquals("‹", KeyLabels.keystroke("key.keyboard.left", "Left Arrow"));
        assertEquals("›", KeyLabels.keystroke("key.keyboard.right", "Right Arrow"));
        assertEquals("Shf", KeyLabels.keystroke("key.keyboard.left.shift", "Левый Shift"));
        assertEquals("Spc", KeyLabels.keystroke("key.keyboard.space", "Пробел"));
        assertEquals("—", KeyLabels.keystroke(KeyLabels.UNBOUND, "Не назначено"));
        assertEquals("‹ ›", KeyLabels.sanitizeGlyphs("← →"));

        for (String s : List.of("↑", "↓", "‹", "›", "—", "Shf", "Spc")) {
            assertTrue(Glyphs.covers(s), s);
        }
    }

    @Test
    void oneTimeZoomConflictResetClearsSaveToolbarOnceAndPreservesManualRebind(@TempDir Path dir) throws Exception {
        Path cfgFile = dir.resolve("config.json");
        PhaseConfig config = ConfigIO.read(cfgFile);
        assertFalse(config.zoomConflictCleared);

        AtomicReference<String> saveToolbarKey = new AtomicReference<>(PhaseKeys.KEY_C);
        AtomicInteger saves = new AtomicInteger();

        // Before first-run fix: Zoom and Save Hotbar Activator conflict on C.
        BindConflicts before = BindConflicts.of(List.of(
                new Entry("key.phase-core.zoom", PhaseKeys.KEY_C),
                new Entry(PhaseKeys.SAVE_TOOLBAR_ID, saveToolbarKey.get()),
                new Entry("key.forward", "key.keyboard.w")
        ), Entry::key);
        assertEquals(1, before.conflictCount());

        // First launch: clears Save Hotbar Activator and writes zoomConflictCleared = true.
        boolean cleared = PhaseKeys.resolveInitialZoomConflict(
                config,
                saveToolbarKey.get(),
                () -> saveToolbarKey.set(BindConflicts.UNBOUND),
                () -> {
                    saves.incrementAndGet();
                    try {
                        ConfigIO.write(cfgFile, config);
                    } catch (Exception e) {
                        throw new RuntimeException(e);
                    }
                }
        );
        assertTrue(cleared);
        assertTrue(config.zoomConflictCleared);
        assertEquals(BindConflicts.UNBOUND, saveToolbarKey.get());
        assertEquals(1, saves.get());

        // Zero conflicts after first-run fix.
        List<Entry> afterList = new ArrayList<>();
        afterList.add(new Entry("key.phase-core.zoom", PhaseKeys.KEY_C));
        afterList.add(new Entry(PhaseKeys.SAVE_TOOLBAR_ID, saveToolbarKey.get()));
        afterList.add(new Entry("key.forward", "key.keyboard.w"));
        assertEquals(0, BindConflicts.of(afterList, Entry::key).conflictCount());

        // Player manually binds Save Hotbar Activator back to C; next launch must NOT overwrite it.
        saveToolbarKey.set(PhaseKeys.KEY_C);
        PhaseConfig reloaded = ConfigIO.read(cfgFile);
        assertTrue(reloaded.zoomConflictCleared);
        boolean secondRun = PhaseKeys.resolveInitialZoomConflict(
                reloaded,
                saveToolbarKey.get(),
                () -> saveToolbarKey.set(BindConflicts.UNBOUND),
                saves::incrementAndGet
        );
        assertFalse(secondRun);
        assertEquals(PhaseKeys.KEY_C, saveToolbarKey.get());
        assertEquals(1, saves.get());
    }
}
