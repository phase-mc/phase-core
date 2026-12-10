package dev.phasecore.ui.screen;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the pause sheet says about the world: day, clock, moon phase and when coordinates may be shown. */
class PauseInfoTest {
    private static final Path LANG = Path.of("src/main/resources/assets/phase-core/lang");

    @Test
    void dayCountsFromOneLikeTheLauncher() {
        assertEquals(1, PauseInfo.day(0));
        assertEquals(1, PauseInfo.day(23_999));
        assertEquals(2, PauseInfo.day(24_000));
        assertEquals(148, PauseInfo.day(147 * 24_000L + 5_000L));
    }

    @Test
    void clockStartsAtSixInTheMorning() {
        assertEquals("06:00", PauseInfo.clock(0));
        assertEquals("06:30", PauseInfo.clock(500));
        assertEquals("12:00", PauseInfo.clock(6_000));
        assertEquals("18:00", PauseInfo.clock(12_000));
        assertEquals("00:00", PauseInfo.clock(18_000));
        assertEquals("05:59", PauseInfo.clock(23_999));
        assertEquals("06:40", PauseInfo.clock(24_000L * 147 + 667));
    }

    @Test
    void moonPhaseFollowsTheDaysOfTheOverworld() {
        assertEquals(0, PauseInfo.moonPhase(0));
        assertEquals(1, PauseInfo.moonPhase(24_000));
        assertEquals(4, PauseInfo.moonPhase(4 * 24_000L + 100));
        assertEquals(1, PauseInfo.moonPhase(9 * 24_000L), "eight phases, then again");
    }

    @Test
    void worldPhaseMapsToTheLitShareAndSide() {
        assertEquals(1f, PauseInfo.fullness(0), 1e-6f, "full");
        assertEquals(0f, PauseInfo.fullness(4), 1e-6f, "new");
        assertEquals(0.5f, PauseInfo.fullness(2), 1e-6f);
        assertEquals(0.5f, PauseInfo.fullness(6), 1e-6f);
        assertEquals(0.75f, PauseInfo.fullness(7), 1e-6f);
        assertTrue(PauseInfo.waning(1) && PauseInfo.waning(2) && PauseInfo.waning(3), "1-3 wane: light on the left");
        assertFalse(PauseInfo.waning(0) || PauseInfo.waning(4) || PauseInfo.waning(5) || PauseInfo.waning(7));
        assertEquals("phase-core.moon.7", PauseInfo.moonKey(7));
        assertEquals("phase-core.moon.1", PauseInfo.moonKey(9));
        assertEquals("phase-core.moon.7", PauseInfo.moonKey(-1));
    }

    @Test
    void coordinatesOnlyWhereTheGameShowsThem() {
        assertTrue(PauseInfo.showCoordinates(false, false));
        assertFalse(PauseInfo.showCoordinates(true, false), "reduced debug info (option or game rule)");
        assertFalse(PauseInfo.showCoordinates(false, true), "streamer mode hides the place");
        assertFalse(PauseInfo.showCoordinates(true, true));
    }

    @Test
    void coordinatesUseATrueMinus() {
        assertEquals("128", PauseInfo.coordinate(128.7));
        assertEquals("−512", PauseInfo.coordinate(-511.2));
        assertEquals("0", PauseInfo.coordinate(0.4));
        assertEquals("−1", PauseInfo.coordinate(-0.4), "floor, as the debug screen counts blocks");
    }

    @Test
    void moonNamesExistInBothLanguages() throws Exception {
        JsonObject ru = JsonParser.parseString(Files.readString(LANG.resolve("ru_ru.json"), StandardCharsets.UTF_8)).getAsJsonObject();
        JsonObject en = JsonParser.parseString(Files.readString(LANG.resolve("en_us.json"), StandardCharsets.UTF_8)).getAsJsonObject();
        for (int p = 0; p < 8; p++) {
            String key = PauseInfo.moonKey(p);
            assertTrue(ru.has(key) && en.has(key), key);
            assertNotEquals(ru.get(key).getAsString(), en.get(key).getAsString(), key);
        }
        assertEquals("растущая луна", ru.get(PauseInfo.moonKey(7)).getAsString());
    }
}
