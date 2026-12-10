package dev.phasecore.ui;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.phasecore.ui.screen.PauseScreen;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The pause sheet: the LAN tile for closed and open worlds, who may change the difficulty, its texts. */
class PauseScreenTest {
    private static final Path LANG = Path.of("src/main/resources/assets/phase-core/lang");

    @Test
    void lanTileReflectsWhoPlaysAndWhetherTheWorldIsOpen() throws Exception {
        assertFalse(PauseScreen.isLanOpen(-1));
        assertFalse(PauseScreen.isLanOpen(0));
        assertTrue(PauseScreen.isLanOpen(25565));

        assertEquals("phase-core.pause.tile.lan_share", PauseScreen.lanTileKey(true, -1), "host, world closed");
        assertEquals("phase-core.pause.tile.lan_share", PauseScreen.lanTileKey(true, 0));
        assertEquals("phase-core.pause.tile.lan_open", PauseScreen.lanTileKey(true, 51234), "host, world open");
        assertEquals("phase-core.pause.tile.lan", PauseScreen.lanTileKey(false, -1), "a server or a joined LAN world");
        assertEquals("phase-core.pause.tile.lan", PauseScreen.lanTileKey(false, 25565));

        JsonObject ru = JsonParser.parseString(Files.readString(LANG.resolve("ru_ru.json"), StandardCharsets.UTF_8)).getAsJsonObject();
        JsonObject en = JsonParser.parseString(Files.readString(LANG.resolve("en_us.json"), StandardCharsets.UTF_8)).getAsJsonObject();
        assertEquals("Для друзей", ru.get("phase-core.pause.tile.lan_share").getAsString());
        assertEquals("Мир открыт", ru.get("phase-core.pause.tile.lan_open").getAsString());
        assertNotEquals(en.get("phase-core.pause.tile.lan_share").getAsString(), en.get("phase-core.pause.tile.lan_open").getAsString());
    }

    @Test
    void difficultyOnlyWhereThePlayerMayChangeIt() {
        assertTrue(PauseScreen.difficultyAvailable(true, false, false), "host of a local world");
        assertFalse(PauseScreen.difficultyAvailable(false, false, false), "multiplayer server or a joined LAN world");
        assertFalse(PauseScreen.difficultyAvailable(true, true, false), "hardcore");
        assertFalse(PauseScreen.difficultyAvailable(true, false, true), "locked for good");
    }

    @Test
    void pauseTextsExistInBothLanguages() throws Exception {
        JsonObject ru = JsonParser.parseString(Files.readString(LANG.resolve("ru_ru.json"), StandardCharsets.UTF_8)).getAsJsonObject();
        JsonObject en = JsonParser.parseString(Files.readString(LANG.resolve("en_us.json"), StandardCharsets.UTF_8)).getAsJsonObject();
        for (String key : new String[]{"phase-core.pause.difficulty", "phase-core.pause.difficulty_lock",
                "phase-core.pause.vanilla_menu", "phase-core.pause.save_quit", "phase-core.pause.disconnect",
                "phase-core.opt.difficulty.peaceful", "phase-core.opt.difficulty.easy",
                "phase-core.opt.difficulty.normal", "phase-core.opt.difficulty.hard",
                "phase-core.settings.difficulty_lock.title", "phase-core.settings.difficulty_lock.body"}) {
            assertTrue(ru.has(key) && en.has(key), key);
        }
        assertEquals("Меню Minecraft", ru.get("phase-core.pause.vanilla_menu").getAsString());
    }
}
