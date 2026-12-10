package dev.phasecore.config;

import com.google.gson.JsonElement;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Schema 4: "no_hurt_cam" and "low_fire" became switches of "clean_view" with the same picture as before. */
class ConfigV4Test {
    private static String v3(boolean tilt, boolean fire, boolean clean, String cleanSettings) {
        return "{\"schemaVersion\":3,\"modules\":{"
                + "\"no_hurt_cam\":{\"enabled\":" + tilt + ",\"settings\":{\"toggle_key\":72}},"
                + "\"low_fire\":{\"enabled\":" + fire + ",\"settings\":{\"fire_offset\":0.5,\"toggle_key\":75}},"
                + "\"clean_view\":{\"enabled\":" + clean + ",\"settings\":{" + cleanSettings + "}},"
                + "\"fps\":{\"enabled\":false,\"settings\":{}}},"
                + "\"presets\":[{\"id\":\"custom-1\",\"modules\":{\"no_hurt_cam\":true,\"clean_view\":false,\"fps\":true}},"
                + "{\"id\":\"custom-2\",\"modules\":{\"low_fire\":false,\"no_hurt_cam\":false,\"clean_view\":false}}]}";
    }

    private static ModuleState clean(PhaseConfig c) {
        assertNull(c.modules.get("no_hurt_cam"));
        assertNull(c.modules.get("low_fire"));
        return c.modules.get("clean_view");
    }

    private static boolean flag(ModuleState s, String id) {
        JsonElement e = s.settings.get(id);
        return e.getAsBoolean();
    }

    @Test
    void oldModulesTurnIntoSwitchesOfCleanView() {
        ModuleState s = clean(ConfigIO.fromJson(v3(true, false, false, "\"hide_vignette\":true,\"hide_safe_fire\":true")));
        assertTrue(s.enabled);
        assertTrue(flag(s, "hide_hurt_tilt"));
        assertFalse(flag(s, "low_fire"));
        // clean view was off, so its own parts stay invisible
        assertFalse(flag(s, "hide_vignette"));
        assertFalse(flag(s, "hide_safe_fire"));
        assertEquals(0.5f, s.settings.get("fire_offset").getAsFloat());
    }

    @Test
    void cleanViewKeepsItsOwnParts() {
        ModuleState s = clean(ConfigIO.fromJson(v3(false, true, true, "\"hide_vignette\":false")));
        assertTrue(s.enabled);
        assertFalse(flag(s, "hide_hurt_tilt"));
        assertTrue(flag(s, "low_fire"));
        assertFalse(flag(s, "hide_vignette"));
        assertTrue(flag(s, "hide_safe_fire"));
    }

    @Test
    void everythingOffStaysOffAndKeepsDefaults() {
        ModuleState s = clean(ConfigIO.fromJson(v3(false, false, false, "\"hide_vignette\":false")));
        assertFalse(s.enabled);
        assertFalse(s.settings.containsKey("hide_hurt_tilt"));
        assertFalse(flag(s, "hide_vignette"));
    }

    @Test
    void hotkeyMovesUnlessCleanViewHasItsOwn() {
        assertEquals(72, clean(ConfigIO.fromJson(v3(true, true, true, ""))).settings.get("toggle_key").getAsInt());
        assertEquals(80, clean(ConfigIO.fromJson(v3(true, true, true, "\"toggle_key\":80"))).settings.get("toggle_key").getAsInt());
    }

    @Test
    void customPresetsAreMergedToo() {
        PhaseConfig c = ConfigIO.fromJson(v3(false, false, false, ""));
        assertEquals(Boolean.TRUE, c.presets.get(0).modules.get("clean_view"));
        assertEquals(Boolean.TRUE, c.presets.get(0).modules.get("fps"));
        assertFalse(c.presets.get(0).modules.containsKey("no_hurt_cam"));
        assertEquals(Boolean.FALSE, c.presets.get(1).modules.get("clean_view"));
        // presets survive even when the modules section is missing
        PhaseConfig bare = ConfigIO.fromJson("{\"presets\":[{\"id\":\"custom-1\",\"modules\":{\"low_fire\":true}}]}");
        assertEquals(Boolean.TRUE, bare.presets.get(0).modules.get("clean_view"));
    }

    @Test
    void upgradeIsStable() {
        PhaseConfig once = ConfigIO.fromJson(v3(true, false, false, ""));
        String json = ConfigIO.toJson(once);
        assertEquals(json, ConfigIO.toJson(ConfigIO.fromJson(json)));
        assertEquals(PhaseConfig.SCHEMA_VERSION, once.schemaVersion);
    }

    @Test
    void oldFileIsKeptOnce(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("config.json");
        String old = v3(true, true, false, "");
        Files.writeString(file, old);
        PhaseConfig c = ConfigIO.read(file);
        Path copy = dir.resolve("config.json.v3");
        assertEquals(old, Files.readString(copy));
        ConfigIO.write(file, c);
        ConfigIO.read(file);
        assertEquals(old, Files.readString(copy));
        assertFalse(Files.exists(dir.resolve("config.json.v4")));
        // a later downgrade and upgrade does not overwrite the first copy
        Files.writeString(file, v3(false, false, false, ""));
        ConfigIO.read(file);
        assertEquals(old, Files.readString(copy));
    }

    @Test
    void oldSpaceBecomesACategoryOfThePult() {
        assertEquals("combat", new PhaseConfig().pultCategory);
        assertEquals("combat", ConfigIO.fromJson("{\"schemaVersion\":4,\"moduleSpace\":\"visuals\"}").pultCategory);
        assertEquals("interface", ConfigIO.fromJson("{\"schemaVersion\":4,\"moduleSpace\":\"mods\"}").pultCategory);
        assertEquals("interface", ConfigIO.fromJson("{\"schemaVersion\":4,\"moduleSpace\":\"cheats\"}").pultCategory);
        assertEquals("combat", ConfigIO.fromJson("{\"schemaVersion\":4,\"moduleSpace\":{\"a\":1}}").pultCategory);
        assertEquals("combat", ConfigIO.fromJson("{\"schemaVersion\":7,\"pultCategory\":\"cheats\"}").pultCategory);
        assertEquals("world", ConfigIO.fromJson("{\"schemaVersion\":7,\"pultCategory\":\"world\"}").pultCategory);
    }

    @Test
    void untouchedOldWidgetPlacesMoveAndChosenOnesStay() {
        String old = "{\"schemaVersion\":3,\"hud\":{\"sprint_status\":{\"ax\":0,\"ay\":0,\"ox\":4,\"oy\":76,\"scale\":1},"
                + "\"potion_hud\":{\"ax\":1,\"ay\":0.5,\"ox\":-40,\"oy\":0,\"scale\":1}}}";
        PhaseConfig c = ConfigIO.fromJson(old);
        assertFalse(c.hud.containsKey("sprint_status"));
        assertEquals(-40, c.hud.get("potion_hud").ox);
        // in the current schema the same place is the player's own choice
        assertTrue(ConfigIO.fromJson(old.replace(":3,", ":4,")).hud.containsKey("sprint_status"));
    }
}
