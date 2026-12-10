package dev.phasecore.config;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.phasecore.combat.FriendList;
import dev.phasecore.combat.FriendsFile;
import dev.phasecore.combat.FriendsSync;
import dev.phasecore.module.ModuleManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Schema 10: the loaded config is remembered, saved presets become config files, friends move into friends.json. */
class ConfigV10Test {
    private static final String OLD = "{\"schemaVersion\":9,\"accent\":\"mint\","
            + "\"presets\":[{\"id\":\"custom-1\",\"modules\":{\"fps\":true,\"zoom\":false,\"not_a_module\":true}},"
            + "{\"id\":\"custom-2\",\"modules\":{\"cps\":true}},{\"id\":\"../evil\",\"modules\":{}}],"
            + "\"friends\":[{\"name\":\"Steve\"},{\"name\":\"Alex\",\"uuid\":\"0f6d2b7e-1c1e-4c6b-9a1a-1f2e3d4c5b6a\"}]}";

    @Test
    void theActiveConfigIsAnIdOrNothing() {
        assertEquals("", new PhaseConfig().activeConfig);
        assertEquals("vecher-pvp", ConfigIO.fromJson("{\"activeConfig\":\"vecher-pvp\"}").activeConfig);
        assertEquals("phase-pvp", ConfigIO.fromJson("{\"activeConfig\":\"phase-pvp\"}").activeConfig);
        assertEquals("", ConfigIO.fromJson("{\"activeConfig\":\"../x\"}").activeConfig);
        assertEquals("", ConfigIO.fromJson("{\"activeConfig\":{\"a\":1}}").activeConfig);
        assertEquals("", ConfigIO.fromJson("{\"activeConfig\":\"" + "a".repeat(41) + "\"}").activeConfig);
        assertEquals(10, ConfigIO.fromJson("{}").schemaVersion);
    }

    @Test
    void emptyOldListsAreNoLongerWritten() {
        JsonObject o = JsonParser.parseString(ConfigIO.toJson(new PhaseConfig())).getAsJsonObject();
        assertFalse(o.has("presets"));
        assertFalse(o.has("friends"));
        assertTrue(o.has("activeConfig"));
    }

    @Test
    void savedPresetsBecomeConfigFilesOnce(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve("config.json"), OLD);
        ConfigManager manager = new ConfigManager(dir, new ModuleManager(), List::of);
        manager.load();
        assertEquals(3, manager.data().presets.size(), "read as they were; the move cleans them");
        manager.movePresets(n -> PresetMigration.name("ru", n), 1000L);

        ConfigStore store = manager.configs();
        List<NamedConfig> moved = store.list();
        assertEquals(List.of("svoy-1", "svoy-2"), moved.stream().map(c -> c.id).sorted().toList());
        NamedConfig first = store.read("svoy-1").orElseThrow();
        assertEquals("Свой 1", first.name);
        assertEquals(Boolean.TRUE, first.modules.get("fps").enabled);
        assertEquals(Boolean.FALSE, first.modules.get("zoom").enabled);
        assertFalse(first.modules.containsKey("not_a_module"));
        assertTrue(first.modules.get("fps").settings.isEmpty(), "a preset only switched modules");
        assertEquals("mint", manager.data().accent);

        String saved = Files.readString(dir.resolve("config.json"));
        assertFalse(saved.contains("\"presets\""), "config.json forgets them once they are files");
        assertTrue(Files.exists(dir.resolve("config.json.v9")), "the old file is kept once");

        ConfigManager again = new ConfigManager(dir, new ModuleManager(), List::of);
        again.load();
        again.movePresets(n -> PresetMigration.name("en", n), 2000L);
        assertEquals(2, store.list().size(), "no second move");
    }

    @Test
    void aRepeatedMoveWritesNothingTwice(@TempDir Path dir) throws Exception {
        PhaseConfig c = ConfigIO.fromJson(OLD);
        ConfigStore store = new ConfigStore(dir.resolve("configs"));
        assertEquals(2, PresetMigration.run(c.presets, store, n -> PresetMigration.name("en", n), 1L));
        assertEquals(2, PresetMigration.run(c.presets, store, n -> PresetMigration.name("en", n), 2L));
        assertEquals(List.of("Custom 1", "Custom 2"), store.list().stream().map(x -> x.name).sorted().toList());
    }

    @Test
    void friendsMoveIntoTheirOwnFile(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve("config.json"), OLD);
        ConfigManager manager = new ConfigManager(dir, new ModuleManager(), List::of);
        manager.load();
        FriendList list = new FriendList();
        FriendsSync sync = new FriendsSync(dir.resolve("friends.json"), list, () -> 5000L);
        assertTrue(sync.start(manager.data().friends));
        manager.friendsMoved();
        assertEquals(2, list.size());
        FriendsFile.Data file = FriendsFile.read(dir.resolve("friends.json")).orElseThrow();
        assertEquals(5000L, file.updatedAt());
        assertEquals("Steve", file.friends().get(0).name);
        assertFalse(Files.readString(dir.resolve("config.json")).contains("\"friends\""));
    }
}
