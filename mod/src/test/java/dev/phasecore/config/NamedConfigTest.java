package dev.phasecore.config;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import dev.phasecore.module.Module;
import dev.phasecore.module.ModuleManager;
import dev.phasecore.module.impl.HitSounds;
import dev.phasecore.module.setting.Setting;
import dev.phasecore.module.preset.BuiltInConfigs;
import dev.phasecore.visual.Crosshair;
import dev.phasecore.visual.PhaseIsland;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Named configs: what they carry, how they load, their files and ids. */
class NamedConfigTest {
    private static ModuleManager modules() {
        ModuleManager m = new ModuleManager();
        m.register(new Crosshair());
        m.register(new HitSounds());
        m.register(new PhaseIsland());
        return m;
    }

    private static Setting<?> setting(ModuleManager m, String module, String id) {
        for (Setting<?> s : m.find(module).orElseThrow().settings()) {
            if (s.id().equals(id)) {
                return s;
            }
        }
        throw new AssertionError(id);
    }

    @Test
    void aConfigRoundTripsThroughItsFile() {
        ModuleManager live = modules();
        live.setEnabled("crosshair", true);
        setting(live, "crosshair", "crosshair_size").load(new JsonPrimitive(7.5f));
        setting(live, "crosshair", "crosshair_shape").load(new JsonPrimitive("ring"));
        Module island = live.find("phase_island").orElseThrow();
        island.hudElements().getFirst().setPosition(new HudPosition(1f, 1f, -6, -10, 1.25f));

        NamedConfig saved = ConfigSets.capture(live, "ice", "glass");
        saved.name = "Вечер PvP";
        NamedConfig read = NamedConfig.parse(saved.toFileJson());
        assertNotNull(read);
        assertEquals("Вечер PvP", read.name);
        assertEquals("ice", read.accent);
        assertEquals("glass", read.hudStyle);
        assertEquals(new NamedConfig.Hud(-6, -10, 1.25f, "bottom_right"), read.modules.get("phase_island").hud);

        ModuleManager other = modules();
        ConfigSets.apply(read, other);
        assertTrue(other.find("crosshair").orElseThrow().isEnabled());
        assertEquals(new JsonPrimitive(7.5f), setting(other, "crosshair", "crosshair_size").toJson());
        assertEquals(new JsonPrimitive("ring"), setting(other, "crosshair", "crosshair_shape").toJson());
        HudPosition p = other.find("phase_island").orElseThrow().hudElements().getFirst().position();
        assertEquals(1f, p.ax);
        assertEquals(1f, p.ay);
        assertEquals(-6, p.ox);
        assertEquals(1.25f, p.scale);
        assertTrue(ConfigSets.matches(read, other, "ice", "glass"));
        assertFalse(ConfigSets.matches(read, other, "sun", "glass"), "another accent is a change");
        setting(other, "crosshair", "crosshair_size").load(new JsonPrimitive(3f));
        assertFalse(ConfigSets.matches(read, other, "ice", "glass"));
    }

    @Test
    void personalValuesNeverTravel() {
        ModuleManager live = modules();
        setting(live, "hit_sounds", "hit_sound_file").load(new JsonPrimitive("my song.ogg"));
        live.find("crosshair").orElseThrow().toggleKey().load(new JsonPrimitive(72));
        NamedConfig c = ConfigSets.capture(live, "sun", "plate");
        String json = c.toFileJson();
        assertFalse(json.contains("my song"), "own .ogg names stay home");
        assertFalse(json.contains("toggle_key"), "key bindings stay home");
        assertTrue(c.modules.get("hit_sounds").settings.containsKey("hit_sound_volume"));

        // a file that carries them anyway changes nothing personal
        NamedConfig foreign = NamedConfig.parse("{\"kind\":\"phase-config\",\"name\":\"x\",\"modules\":{"
                + "\"hit_sounds\":{\"settings\":{\"hit_sound_file\":\"evil.ogg\",\"toggle_key\":65}},"
                + "\"crosshair\":{\"settings\":{\"toggle_key\":66}}}}");
        ModuleManager other = modules();
        setting(other, "hit_sounds", "hit_sound_file").load(new JsonPrimitive("mine.ogg"));
        ConfigSets.apply(foreign, other);
        assertEquals(new JsonPrimitive("mine.ogg"), setting(other, "hit_sounds", "hit_sound_file").toJson());
        assertFalse(other.find("crosshair").orElseThrow().toggleKey().bound());
    }

    @Test
    void loadingTakesOnlyWhatItKnowsAndClampsIt() {
        NamedConfig c = NamedConfig.parse("{\"schema\":1,\"kind\":\"phase-config\",\"name\":\"  A\\u0007B  \","
                + "\"accent\":\"purple\",\"hudStyle\":\"neon\",\"extra\":[1,2],\"modules\":{"
                + "\"not_a_module\":{\"enabled\":true,\"settings\":{\"x\":1}},"
                + "\"../evil\":{\"enabled\":true},"
                + "\"crosshair\":{\"enabled\":\"yes\",\"settings\":{\"crosshair_size\":500,\"crosshair_shape\":\"star\","
                + "\"crosshair_gap\":{\"nested\":1},\"unknown_key\":true}},"
                + "\"phase_island\":{\"hud\":{\"x\":99999,\"y\":-3,\"scale\":9,\"anchor\":\"top_center\"}},"
                + "\"hit_sounds\":{\"hud\":{\"x\":1,\"y\":1,\"anchor\":\"nowhere\"}}}}");
        assertNotNull(c);
        assertEquals("AB", c.name, "control characters are dropped");
        assertNull(c.accent, "an unknown accent is ignored");
        assertNull(c.hudStyle);
        assertFalse(c.modules.containsKey("../evil"));
        assertNull(c.modules.get("crosshair").enabled, "a broken switch leaves the switch alone");
        assertFalse(c.modules.get("crosshair").settings.containsKey("crosshair_gap"), "only plain values");
        assertNull(c.modules.get("hit_sounds").hud, "an unknown anchor is no position");

        ModuleManager live = modules();
        boolean before = live.find("crosshair").orElseThrow().isEnabled();
        ConfigSets.apply(c, live);
        assertEquals(before, live.find("crosshair").orElseThrow().isEnabled());
        assertEquals(new JsonPrimitive(12f), setting(live, "crosshair", "crosshair_size").toJson(), "clamped to the slider");
        assertEquals(new JsonPrimitive("cross"), setting(live, "crosshair", "crosshair_shape").toJson(), "unknown option ignored");
        HudPosition p = live.find("phase_island").orElseThrow().hudElements().getFirst().position();
        assertEquals(NamedConfig.MAX_OFFSET, p.ox);
        assertEquals(HudPosition.MAX_SCALE, p.scale);
        assertTrue(ConfigSets.matches(c, live, "sun", "plate"), "values compare as the settings hold them");
    }

    @Test
    void foreignOrBrokenTextIsNoConfig() {
        assertNull(NamedConfig.parse("[]"));
        assertNull(NamedConfig.parse("{oops"));
        assertNull(NamedConfig.parse("{\"kind\":\"skin\",\"name\":\"x\"}"));
        assertNull(NamedConfig.parse("{\"name\":\"x\"}"));
        assertNotNull(NamedConfig.parse("{\"kind\":\"phase-config\"}"));
    }

    @Test
    void namesFollowTheContract() {
        assertTrue(NamedConfig.validName("Вечер PvP"));
        assertTrue(NamedConfig.validName("x".repeat(40)));
        assertFalse(NamedConfig.validName("x".repeat(41)));
        assertFalse(NamedConfig.validName("   "));
        assertFalse(NamedConfig.validName("a\nb"));
        assertFalse(NamedConfig.validName("a‮b"), "no direction overrides");
        assertEquals(40, NamedConfig.cleanName("y".repeat(60)).length());
    }

    @Test
    void idsAreDerivedFromNames() {
        Set<String> taken = new HashSet<>();
        assertEquals("vecher-pvp", ConfigStore.deriveId("Вечер PvP", taken::contains));
        assertEquals("config", ConfigStore.deriveId("!!! ???", taken::contains));
        assertEquals("config", ConfigStore.deriveId("", taken::contains));
        assertEquals("a-b-c", ConfigStore.deriveId("--A__b  c--", taken::contains));
        assertEquals("my-phase-pvp", ConfigStore.deriveId("Phase PvP", taken::contains), "built-in ids are never taken");
        assertEquals("my-phase", ConfigStore.deriveId("Phase", taken::contains), "same as the launcher");
        assertEquals("phaser", ConfigStore.deriveId("Phaser", taken::contains));
        assertEquals("khishchnik-shchuka", ConfigStore.deriveId("Хищник щука", taken::contains), "the contract's table");
        assertEquals("y".repeat(40), ConfigStore.deriveId(" !" + "y".repeat(45), taken::contains),
                "dashes go first, then the cut to 40, as in the launcher");
        String long40 = ConfigStore.deriveId("z".repeat(60), taken::contains);
        assertEquals(40, long40.length());
        taken.add("vecher-pvp");
        assertEquals("vecher-pvp-2", ConfigStore.deriveId("Вечер PvP", taken::contains));
        taken.add("vecher-pvp-2");
        assertEquals("vecher-pvp-3", ConfigStore.deriveId("вечер  pvp", taken::contains));
        taken.add(long40);
        String suffixed = ConfigStore.deriveId("z".repeat(60), taken::contains);
        assertEquals("z".repeat(38) + "-2", suffixed, "the suffix fits into 40");
        assertTrue(ConfigStore.validId(suffixed));
        assertFalse(ConfigStore.validId("phase-pvp"));
        assertFalse(ConfigStore.validId("../x"));
    }

    @Test
    void theFolderIsReadCarefully(@TempDir Path dir) throws Exception {
        ConfigStore store = new ConfigStore(dir);
        assertTrue(store.list().isEmpty(), "no folder yet");
        NamedConfig c = new NamedConfig();
        c.name = "Вечер PvP";
        c.accent = "ice";
        NamedConfig.Entry fps = new NamedConfig.Entry();
        fps.enabled = true;
        c.modules.put("fps", fps);
        NamedConfig saved = store.saveAs(c, 1000L);
        assertEquals("vecher-pvp", saved.id);
        assertEquals(1000L, saved.createdAt);
        assertTrue(Files.isRegularFile(dir.resolve("vecher-pvp.json")));
        assertFalse(Files.exists(dir.resolve("vecher-pvp.json.tmp")), "written through a temporary file");
        assertEquals("vecher-pvp-2", store.saveAs(c, 2000L).id);

        Files.writeString(dir.resolve("broken.json"), "{oops");
        Files.writeString(dir.resolve("skin.json"), "{\"kind\":\"skin\"}");
        Files.writeString(dir.resolve("phase-pvp.json"), "{\"kind\":\"phase-config\",\"name\":\"fake\"}");
        Files.writeString(dir.resolve("Bad Id.json"), "{\"kind\":\"phase-config\",\"name\":\"x\"}");
        Files.writeString(dir.resolve("huge.json"), "{\"kind\":\"phase-config\",\"name\":\"" + "x".repeat(300 * 1024) + "\"}");
        Files.writeString(dir.resolve("nameless.json"), "{\"kind\":\"phase-config\"}");
        var list = store.list();
        assertEquals(java.util.List.of("vecher-pvp-2", "vecher-pvp", "nameless"), list.stream().map(x -> x.id).toList(),
                "newest first; broken, foreign, oversized and built-in ids skipped");
        assertEquals("nameless", list.get(2).name, "a config without a name shows its id");

        NamedConfig update = new NamedConfig();
        update.name = "ignored";
        update.hudStyle = "line";
        NamedConfig updated = store.update("vecher-pvp", update, 3000L);
        assertEquals("Вечер PvP", updated.name, "an update keeps the name");
        assertEquals(1000L, updated.createdAt);
        assertEquals("line", store.read("vecher-pvp").orElseThrow().hudStyle);
        assertEquals("Новое имя", store.rename("vecher-pvp", " Новое имя ", 4000L).name);
        assertEquals("Новое имя", store.read("vecher-pvp").orElseThrow().name);
        assertThrows(IllegalArgumentException.class, () -> store.rename("vecher-pvp", "", 5000L));
        assertTrue(store.delete("vecher-pvp"));
        assertFalse(store.delete("vecher-pvp"));
        assertFalse(store.delete("../config"), "ids outside the pattern are never paths");
    }

    @Test
    void theFolderHoldsAHundred(@TempDir Path dir) throws Exception {
        ConfigStore store = new ConfigStore(dir);
        NamedConfig c = new NamedConfig();
        c.name = "Set";
        for (int i = 0; i < ConfigStore.MAX_CONFIGS; i++) {
            store.saveAs(c, i + 1L);
        }
        assertThrows(ConfigStore.FullException.class, () -> store.saveAs(c, 1000L));
        assertEquals(ConfigStore.MAX_CONFIGS, store.list().size());
    }

    @Test
    void builtInsAreReadOnlyAndNamePartsOnly() {
        assertEquals(java.util.List.of("phase-pvp", "phase-survival", "phase-minimal", "phase-eclipse", "phase-full-moon",
                "phase-arena", "phase-vanilla"), BuiltInConfigs.all().stream().map(c -> c.id).toList());
        for (NamedConfig c : BuiltInConfigs.all()) {
            assertTrue(c.builtIn);
            assertNotNull(c.nameKey);
            assertNull(c.accent, "built-ins leave the accent alone");
            assertFalse(c.modules.containsKey("hit_sounds"));
            assertFalse(c.modules.containsKey("friends"));
        }
        NamedConfig copy = BuiltInConfigs.find("phase-arena").orElseThrow();
        copy.modules.clear();
        assertFalse(BuiltInConfigs.find("phase-arena").orElseThrow().modules.isEmpty(), "find gives a copy");
        JsonObject eclipse = BuiltInConfigs.find("phase-eclipse").orElseThrow().toJsonObject(false);
        assertEquals("dot", eclipse.getAsJsonObject("modules").getAsJsonObject("crosshair").getAsJsonObject("settings")
                .get("crosshair_shape").getAsString());
        assertNotNull(JsonParser.parseString(eclipse.toString()));
    }
}
