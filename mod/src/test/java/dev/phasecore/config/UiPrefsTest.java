package dev.phasecore.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Lobby, pause and screens preferences of schema 3: defaults, round trip and migration of older files. */
class UiPrefsTest {
    @Test
    void defaultsKeepEveryPhaseScreenOn() {
        PhaseConfig c = new PhaseConfig();
        assertTrue(c.lobby.quickPlay);
        assertTrue(c.lobby.lanStatus);
        assertTrue(c.pause.blur);
        assertTrue(c.pause.preview);
        assertTrue(c.pause.lanButton);
        assertTrue(c.screens.settings);
        assertTrue(c.screens.pause);
        assertFalse(c.rawInputInitialized);
        assertEquals(0f, c.uiScale);
        assertEquals(10, PhaseConfig.SCHEMA_VERSION);
    }

    @Test
    void roundTripKeepsChangedValues(@TempDir Path dir) throws Exception {
        PhaseConfig c = new PhaseConfig();
        c.theme = "dusk";
        c.rawInputInitialized = true;
        c.uiScale = 1.25f;
        c.lobby.quickPlay = false;
        c.pause.blur = false;
        c.pause.lanButton = false;
        c.screens.settings = false;
        Path file = dir.resolve("config.json");
        ConfigIO.write(file, c);
        PhaseConfig read = ConfigIO.read(file);
        assertEquals("dusk", read.theme);
        assertTrue(read.rawInputInitialized);
        assertEquals(1.25f, read.uiScale);
        assertFalse(read.lobby.quickPlay);
        assertTrue(read.lobby.lanStatus);
        assertFalse(read.pause.blur);
        assertTrue(read.pause.preview);
        assertFalse(read.pause.lanButton);
        assertFalse(read.screens.settings);
        assertTrue(read.screens.pause);
    }

    @Test
    void schemaTwoFileGetsDefaultsAndKeepsModules() {
        PhaseConfig read = ConfigIO.fromJson("{\"schemaVersion\":2,\"theme\":\"moon_ice\",\"reducedMotion\":true,"
                + "\"modules\":{\"fps\":{\"enabled\":true}}}");
        assertNotNull(read);
        assertEquals(PhaseConfig.SCHEMA_VERSION, read.schemaVersion);
        assertEquals("moon_ice", read.theme);
        assertTrue(read.reducedMotion);
        assertTrue(read.modules.get("fps").enabled);
        assertTrue(read.lobby.quickPlay);
        assertTrue(read.pause.preview);
        assertTrue(read.screens.settings);
    }

    @Test
    void schemaOneFileMigratesThroughToThree() {
        PhaseConfig read = ConfigIO.fromJson("{\"schemaVersion\":1,\"modules\":{\"ping\":true}}");
        assertNotNull(read);
        assertEquals(PhaseConfig.SCHEMA_VERSION, read.schemaVersion);
        assertTrue(read.modules.get("ping").enabled);
        assertTrue(read.screens.pause);
    }

    @Test
    void brokenGroupsFallBackWithoutLosingTheFile() {
        PhaseConfig read = ConfigIO.fromJson("{\"schemaVersion\":3,\"theme\":\"dusk\",\"lobby\":\"yes\",\"pause\":null,"
                + "\"screens\":{\"settings\":\"off\",\"pause\":false}}");
        assertNotNull(read);
        assertEquals("dusk", read.theme);
        assertTrue(read.lobby.quickPlay);
        assertTrue(read.pause.blur);
        assertTrue(read.screens.settings, "a wrong type keeps the default");
        assertFalse(read.screens.pause);
    }

    @Test
    void unknownKeysInGroupsAreIgnored() {
        PhaseConfig read = ConfigIO.fromJson("{\"pause\":{\"blur\":false,\"future\":true}}");
        assertNotNull(read);
        assertFalse(read.pause.blur);
    }
}
