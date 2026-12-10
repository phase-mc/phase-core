package dev.phasecore.config;

import com.google.gson.JsonPrimitive;
import dev.phasecore.combat.FriendList;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Schema 9: the friends list, and the hit sound moves out of the hit effects into a module of its own. */
class ConfigV9Test {
    private static final String UUID_A = "0f6d2b7e-1c1e-4c6b-9a1a-1f2e3d4c5b6a";

    @Test
    void olderFilesGetAnEmptyFriendsList() {
        assertTrue(new PhaseConfig().friends.isEmpty());
        PhaseConfig c = ConfigIO.fromJson("{\"schemaVersion\":8,\"theme\":\"eclipse\"}");
        assertNotNull(c);
        assertNotNull(c.friends);
        assertTrue(c.friends.isEmpty());
        assertEquals(10, c.schemaVersion);
    }

    @Test
    void brokenFriendListsDoNotBreakTheFile() {
        assertTrue(ConfigIO.fromJson("{\"schemaVersion\":9,\"friends\":\"Steve\"}").friends.isEmpty());
        assertTrue(ConfigIO.fromJson("{\"schemaVersion\":9,\"friends\":null}").friends.isEmpty());
        PhaseConfig c = ConfigIO.fromJson("{\"schemaVersion\":9,\"theme\":\"dawn\",\"friends\":["
                + "{\"name\":\"Steve\",\"uuid\":\"" + UUID_A + "\"},"
                + "{\"name\":{\"x\":1}},"
                + "{\"name\":\"Alex\",\"uuid\":{\"x\":1}},"
                + "\"loose\",7,null,"
                + "{\"name\":\"bad name\"},"
                + "{\"name\":\"steve\"}]}");
        assertNotNull(c, "the rest of the file is kept");
        assertEquals("dawn", c.theme);
        assertEquals(2, c.friends.size());
        assertEquals("Steve", c.friends.get(0).name);
        assertEquals(UUID_A, c.friends.get(0).uuid);
        assertEquals("Alex", c.friends.get(1).name);
        assertNull(c.friends.get(1).uuid);
    }

    @Test
    void friendsSurviveAddRemoveAndSave(@TempDir Path dir) throws Exception {
        FriendList list = new FriendList();
        PhaseConfig config = new PhaseConfig();
        list.onChange(() -> config.friends = list.export());
        list.add("Steve", UUID.fromString(UUID_A));
        list.add("Alex", null);
        list.add("Kai", null);
        list.remove("alex");
        Path file = dir.resolve("config.json");
        ConfigIO.write(file, config);
        PhaseConfig read = ConfigIO.read(file);
        FriendList loaded = new FriendList();
        loaded.load(read.friends);
        assertEquals(2, loaded.size());
        assertTrue(loaded.contains("Steve", UUID.fromString(UUID_A)));
        assertTrue(loaded.contains("kai"));
        assertFalse(loaded.contains("Alex"));
        assertTrue(Files.readString(file).contains("\"friends\""));
    }

    @Test
    void aChosenHitSoundBecomesItsOwnModule() {
        PhaseConfig c = ConfigIO.fromJson("{\"schemaVersion\":8,\"modules\":{\"hit_effects\":{\"enabled\":true,\"settings\":"
                + "{\"hit_fx_mark\":true,\"hit_fx_sound\":\"bell\",\"hit_fx_volume\":0.35}}}}");
        ModuleState fx = c.modules.get("hit_effects");
        assertNull(fx.settings.get("hit_fx_sound"));
        assertNull(fx.settings.get("hit_fx_volume"));
        assertEquals(new JsonPrimitive(true), fx.settings.get("hit_fx_mark"));
        ModuleState sounds = c.modules.get("hit_sounds");
        assertTrue(sounds.enabled);
        assertEquals(new JsonPrimitive("bell"), sounds.settings.get("hit_sound"));
        assertEquals(new JsonPrimitive("bell"), sounds.settings.get("kill_sound"));
        assertEquals(new JsonPrimitive(0.35), sounds.settings.get("hit_sound_volume"));
    }

    @Test
    void noSoundMeansNoModuleAndNewFilesStayAsTheyAre() {
        PhaseConfig off = ConfigIO.fromJson("{\"schemaVersion\":8,\"modules\":{\"hit_effects\":{\"enabled\":true,\"settings\":"
                + "{\"hit_fx_sound\":\"off\",\"hit_fx_volume\":0.5}}}}");
        assertNull(off.modules.get("hit_sounds"));
        assertNull(off.modules.get("hit_effects").settings.get("hit_fx_sound"));
        PhaseConfig disabled = ConfigIO.fromJson("{\"schemaVersion\":8,\"modules\":{\"hit_effects\":{\"enabled\":false,\"settings\":"
                + "{\"hit_fx_sound\":\"crystal\"}}}}");
        assertFalse(disabled.modules.get("hit_sounds").enabled, "switched like the effects were");
        PhaseConfig current = ConfigIO.fromJson("{\"schemaVersion\":9,\"modules\":{\"hit_sounds\":{\"enabled\":true,\"settings\":"
                + "{\"hit_sound\":\"thud\"}}}}");
        assertEquals(new JsonPrimitive("thud"), current.modules.get("hit_sounds").settings.get("hit_sound"));
    }
}
