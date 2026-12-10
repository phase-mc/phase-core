package dev.phasecore.ui.screen;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** «Continue» picks the right world or server; «N ago» and plural forms read right in both languages. */
class LobbyRulesTest {
    private static final Path LANG = Path.of("src/main/resources/assets/phase-core/lang");
    private static final List<String> SERVERS = List.of("play.example.org", "mc.friends.net:25570", "Last.Added.Org");
    private static final long T = 1_700_000_000_000L;

    @Test
    void nothingToContinueWithoutWorldsAndServers() {
        assertEquals(LobbyRules.Pick.NONE, LobbyRules.choose(false, 0L, List.of(), null, 0L));
        assertEquals(LobbyRules.Pick.NONE, LobbyRules.choose(false, 0L, null, "play.example.org", T));
    }

    @Test
    void newestWorldWithoutAKnownServer() {
        assertEquals(LobbyRules.Pick.WORLD, LobbyRules.choose(true, T, SERVERS, null, 0L));
        assertEquals(LobbyRules.Pick.WORLD, LobbyRules.choose(true, 0L, List.of(), null, 0L), "a world never played yet");
    }

    @Test
    void lastServerOfServersDatWhenThereIsNoWorld() {
        LobbyRules.Pick pick = LobbyRules.choose(false, 0L, SERVERS, null, 0L);
        assertEquals(LobbyRules.Kind.SERVER, pick.kind());
        assertEquals(2, pick.server(), "the server added last");
    }

    @Test
    void serverJoinedAfterTheWorldWins() {
        LobbyRules.Pick pick = LobbyRules.choose(true, T, SERVERS, " MC.friends.net:25570 ", T + 60_000L);
        assertEquals(LobbyRules.Kind.SERVER, pick.kind());
        assertEquals(1, pick.server(), "address matched without case and spaces");
    }

    @Test
    void worldPlayedAfterTheServerWins() {
        assertEquals(LobbyRules.Pick.WORLD, LobbyRules.choose(true, T, SERVERS, "play.example.org", T - 1L));
        assertEquals(LobbyRules.Pick.WORLD, LobbyRules.choose(true, T, SERVERS, "play.example.org", T), "a tie keeps the world");
    }

    @Test
    void recordedServerNoLongerSavedIsIgnored() {
        assertEquals(LobbyRules.Pick.WORLD, LobbyRules.choose(true, T, SERVERS, "gone.example.org", T + 1L));
        LobbyRules.Pick pick = LobbyRules.choose(false, 0L, SERVERS, "gone.example.org", T);
        assertEquals(2, pick.server(), "falls back to the last server of the list");
        assertEquals(0, LobbyRules.choose(false, 0L, SERVERS, "play.example.org", T).server(), "recorded server without worlds");
    }

    @Test
    void agoPicksTheLargestWholeUnit() {
        assertEquals(new LobbyRules.Ago(LobbyRules.Unit.NOW, 0), LobbyRules.ago(T, T - 59_000L));
        assertEquals(new LobbyRules.Ago(LobbyRules.Unit.NOW, 0), LobbyRules.ago(T, T + 5_000L), "a clock ahead counts as now");
        assertEquals(new LobbyRules.Ago(LobbyRules.Unit.MINUTES, 1), LobbyRules.ago(T, T - 60_000L));
        assertEquals(new LobbyRules.Ago(LobbyRules.Unit.MINUTES, 59), LobbyRules.ago(T, T - 59 * 60_000L - 59_000L));
        assertEquals(new LobbyRules.Ago(LobbyRules.Unit.HOURS, 2), LobbyRules.ago(T, T - 2 * 3_600_000L - 1L));
        assertEquals(new LobbyRules.Ago(LobbyRules.Unit.DAYS, 1), LobbyRules.ago(T, T - 24 * 3_600_000L));
        assertEquals(new LobbyRules.Ago(LobbyRules.Unit.DAYS, 29), LobbyRules.ago(T, T - 29 * 24 * 3_600_000L));
        assertEquals(LobbyRules.Unit.DATE, LobbyRules.ago(T, T - 30 * 24 * 3_600_000L).unit());
    }

    @Test
    void russianHasThreeFormsEnglishTwo() {
        long[] ones = {1, 21, 101, 1001};
        long[] fews = {2, 3, 4, 22, 34, 102};
        long[] manys = {0, 5, 11, 12, 13, 14, 15, 19, 20, 25, 111, 112, 114};
        for (long n : ones) {
            assertEquals("one", LobbyRules.plural(true, n), "ru " + n);
        }
        for (long n : fews) {
            assertEquals("few", LobbyRules.plural(true, n), "ru " + n);
        }
        for (long n : manys) {
            assertEquals("many", LobbyRules.plural(true, n), "ru " + n);
        }
        assertEquals("one", LobbyRules.plural(false, 1));
        assertEquals("many", LobbyRules.plural(false, 0));
        assertEquals("many", LobbyRules.plural(false, 2));
        assertEquals("many", LobbyRules.plural(false, 21));
    }

    @Test
    void pluralFamiliesExistInBothLanguages() throws Exception {
        JsonObject ru = JsonParser.parseString(Files.readString(LANG.resolve("ru_ru.json"), StandardCharsets.UTF_8)).getAsJsonObject();
        JsonObject en = JsonParser.parseString(Files.readString(LANG.resolve("en_us.json"), StandardCharsets.UTF_8)).getAsJsonObject();
        for (String family : new String[]{"phase-core.lobby.worlds", "phase-core.lobby.servers", "phase-core.ago.minutes",
                "phase-core.ago.hours", "phase-core.ago.days"}) {
            for (String form : new String[]{"one", "few", "many"}) {
                String key = family + "." + form;
                assertTrue(ru.has(key) && en.has(key), key);
            }
        }
        assertEquals("%s мира", ru.get("phase-core.lobby.worlds.few").getAsString());
        assertEquals("%s серверов", ru.get("phase-core.lobby.servers.many").getAsString());
    }
}
