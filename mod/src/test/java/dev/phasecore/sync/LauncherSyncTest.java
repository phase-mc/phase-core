package dev.phasecore.sync;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LauncherSyncTest {
    private static final String SAMPLE = "{\"schema\":1,\"language\":\"ru\",\"profileId\":\"default\","
            + "\"profileName\":\"Основной\",\"fpsPreset\":\"balanced\",\"launcherVersion\":\"0.2.0\"}";

    @Test
    void parsesTheContract() {
        LauncherSync sync = LauncherSyncIO.parse(SAMPLE).orElseThrow();
        assertEquals(1, sync.schema);
        assertEquals("ru", sync.language);
        assertEquals("Основной", sync.profileName);
        assertEquals("balanced", sync.fpsPreset);
    }

    @Test
    void unknownLanguageAndBrokenFiles() {
        assertNull(LauncherSyncIO.parse("{\"language\":\"de\"}").orElseThrow().language);
        assertNull(LauncherSyncIO.parse("{\"language\":5}").orElseThrow().language);
        assertTrue(LauncherSyncIO.parse("{oops").isEmpty());
        assertTrue(LauncherSyncIO.parse("").isEmpty());
        assertTrue(LauncherSyncIO.parse("[]").isEmpty());
    }

    @Test
    void languageCodesMap() {
        assertEquals("ru_ru", LauncherSync.gameLanguage("ru"));
        assertEquals("en_us", LauncherSync.gameLanguage("en"));
        assertEquals("en_us", LauncherSync.gameLanguage(null));
        assertEquals("ru", LauncherSync.syncLanguage("ru_ru"));
        assertEquals("en", LauncherSync.syncLanguage("en_gb"));
        assertNull(LauncherSync.syncLanguage("de_de"));
        assertTrue(LauncherSync.matches("en", "en_us"));
        assertFalse(LauncherSync.matches("ru", "en_us"));
    }

    @Test
    void writingKeepsOtherFields(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("launcher-sync.json");
        Files.writeString(file, SAMPLE);
        LauncherSyncIO.writeLanguage(file, "en");
        JsonObject o = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
        assertEquals("en", o.get("language").getAsString());
        assertEquals("Основной", o.get("profileName").getAsString());
        assertEquals("0.2.0", o.get("launcherVersion").getAsString());
        assertEquals(1, o.get("schema").getAsInt());
        assertFalse(Files.exists(dir.resolve("launcher-sync.json.tmp")));
    }

    @Test
    void writingWithoutFileCreatesMinimalOne(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("sub").resolve("launcher-sync.json");
        LauncherSyncIO.writeLanguage(file, "ru");
        LauncherSync sync = LauncherSyncIO.read(file).orElseThrow();
        assertEquals("ru", sync.language);
        assertEquals(1, sync.schema);
        assertThrows(IllegalArgumentException.class, () -> LauncherSyncIO.withLanguage(SAMPLE, "de"));
    }

    @Test
    void theAccentIsReadWhenTheLauncherWroteOne() {
        assertNull(LauncherSyncIO.parse(SAMPLE).orElseThrow().accent, "an older launcher wrote none");
        assertEquals("ice", LauncherSyncIO.parse("{\"accent\":\"ice\",\"theme\":\"light\"}").orElseThrow().accent);
        assertNull(LauncherSyncIO.parse("{\"accent\":\"purple\"}").orElseThrow().accent);
        assertNull(LauncherSyncIO.parse("{\"accent\":7}").orElseThrow().accent);
    }

    @Test
    void writingTheAccentKeepsEveryOtherField(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("launcher-sync.json");
        Files.writeString(file, "{\"schema\":1,\"language\":\"ru\",\"profileId\":\"default\",\"accent\":\"sun\","
                + "\"theme\":\"light\",\"futureField\":{\"a\":[1,2]},\"launcherVersion\":\"0.4.0\"}");
        LauncherSyncIO.writeAccent(file, "coral");
        JsonObject o = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
        assertEquals("coral", o.get("accent").getAsString());
        assertEquals("ru", o.get("language").getAsString());
        assertEquals("light", o.get("theme").getAsString(), "the theme is the launcher's, untouched");
        assertEquals(2, o.getAsJsonObject("futureField").getAsJsonArray("a").size(), "unknown fields survive");
        assertEquals("0.4.0", o.get("launcherVersion").getAsString());
        LauncherSyncIO.writeLanguage(file, "en");
        o = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
        assertEquals("coral", o.get("accent").getAsString(), "the language write keeps the accent");
        assertEquals("en", o.get("language").getAsString());
        assertThrows(IllegalArgumentException.class, () -> LauncherSyncIO.withAccent(SAMPLE, "purple"));
        assertFalse(Files.exists(dir.resolve("launcher-sync.json.tmp")));
    }
}
