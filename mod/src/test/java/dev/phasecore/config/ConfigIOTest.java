package dev.phasecore.config;

import com.google.gson.JsonPrimitive;
import dev.phasecore.module.Module;
import dev.phasecore.module.ModuleCategory;
import dev.phasecore.module.ModuleManager;
import dev.phasecore.module.setting.BoolSetting;
import dev.phasecore.module.setting.FloatSetting;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConfigIOTest {
    static final class Sample extends Module {
        final BoolSetting flag = add(new BoolSetting("flag", true));
        final FloatSetting amount = add(new FloatSetting("amount", 0.5f, 0f, 1f, 0.05f, FloatSetting.Format.PERCENT));

        Sample() {
            super("sample", ModuleCategory.SYSTEM, false);
        }
    }

    static final class Spot implements Positioned {
        private HudPosition position = new HudPosition(0f, 0f, 4, 4);

        @Override
        public String id() {
            return "spot";
        }

        @Override
        public HudPosition position() {
            return position;
        }

        @Override
        public void setPosition(HudPosition value) {
            position = value.copy();
        }

        @Override
        public HudPosition defaultPosition() {
            return new HudPosition(0f, 0f, 4, 4);
        }
    }

    @Test
    void roundTrip(@TempDir Path dir) throws Exception {
        PhaseConfig config = new PhaseConfig();
        config.theme = "dusk";
        ModuleState state = new ModuleState(true);
        state.settings.put("flag", new JsonPrimitive(false));
        config.modules.put("fps", state);
        config.hud.put("fps", new HudPosition(1f, 0.5f, -4, 8, 1.25f));
        Path file = dir.resolve("phase-core").resolve("config.json");

        ConfigIO.write(file, config);
        PhaseConfig read = ConfigIO.read(file);

        assertEquals(PhaseConfig.SCHEMA_VERSION, read.schemaVersion);
        assertEquals("dusk", read.theme);
        assertTrue(read.modules.get("fps").enabled);
        assertFalse(read.modules.get("fps").settings.get("flag").getAsBoolean());
        HudPosition pos = read.hud.get("fps");
        assertNotNull(pos);
        assertEquals(1f, pos.ax);
        assertEquals(0.5f, pos.ay);
        assertEquals(-4, pos.ox);
        assertEquals(8, pos.oy);
        assertEquals(1.25f, pos.scale);
    }

    @Test
    void schemaOneIsMigrated() {
        PhaseConfig read = ConfigIO.fromJson("{\"schemaVersion\":1,\"modules\":{\"fps\":false,\"ping\":true},"
                + "\"hud\":{\"fps\":{\"ax\":1,\"ay\":0,\"ox\":-4,\"oy\":4}}}");
        assertNotNull(read);
        assertEquals(PhaseConfig.SCHEMA_VERSION, read.schemaVersion);
        assertFalse(read.modules.get("fps").enabled);
        assertTrue(read.modules.get("ping").enabled);
        assertEquals(1f, read.hud.get("fps").scale);
    }

    @Test
    void brokenJsonFallsBackToDefaults(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("config.json");
        Files.writeString(file, "{ \"modules\": [ broken");

        PhaseConfig read = ConfigIO.read(file);

        assertTrue(read.modules.isEmpty());
        assertTrue(read.hud.isEmpty());
        assertFalse(Files.exists(file));
        assertTrue(Files.exists(dir.resolve("config.json.broken")));
    }

    @Test
    void missingFileGivesDefaults(@TempDir Path dir) {
        PhaseConfig read = ConfigIO.read(dir.resolve("absent.json"));
        assertEquals(PhaseConfig.SCHEMA_VERSION, read.schemaVersion);
        assertEquals("eclipse", read.theme);
        assertTrue(read.modules.isEmpty());
    }

    @Test
    void nullSectionsAndBadValuesAreSanitized() {
        PhaseConfig read = ConfigIO.fromJson("{\"schemaVersion\":2,\"modules\":null,\"hud\":{\"a\":{\"ax\":7,\"scale\":9}},"
                + "\"presets\":null,\"theme\":null}");
        assertNotNull(read);
        assertNotNull(read.modules);
        assertNotNull(read.presets);
        assertEquals("eclipse", read.theme);
        assertEquals(1f, read.hud.get("a").ax);
        assertEquals(HudPosition.MAX_SCALE, read.hud.get("a").scale);
        assertNull(ConfigIO.fromJson("[1,2,3]"));
    }

    @Test
    void binderAppliesAndCaptures() {
        ModuleManager modules = new ModuleManager();
        Sample sample = modules.register(new Sample());
        Spot spot = new Spot();
        PhaseConfig config = ConfigIO.fromJson("{\"modules\":{\"sample\":{\"enabled\":true,"
                + "\"settings\":{\"flag\":false,\"amount\":3.0,\"toggle_key\":71}}},"
                + "\"hud\":{\"spot\":{\"ax\":1,\"ay\":1,\"ox\":-2,\"oy\":-2,\"scale\":0.75}}}");
        assertNotNull(config);
        ConfigBinder.apply(config, modules, List.of(spot));
        assertTrue(sample.isEnabled());
        assertFalse(sample.flag.on());
        assertEquals(1f, sample.amount.value());
        assertEquals(71, sample.toggleKey().key());
        assertEquals(0.75f, spot.position().scale);

        sample.flag.set(true);
        PhaseConfig out = ConfigBinder.capture(new PhaseConfig(), modules, List.of(spot));
        assertTrue(out.modules.get("sample").settings.get("flag").getAsBoolean());
        assertEquals("key.keyboard.g", out.modules.get("sample").settings.get("toggle_key").getAsString());
        assertEquals(-2, out.hud.get("spot").ox);
    }

    @Test
    void missingModuleUsesDefaults() {
        ModuleManager modules = new ModuleManager();
        Sample sample = modules.register(new Sample());
        sample.setEnabled(true);
        sample.flag.set(false);
        Spot spot = new Spot();
        spot.setPosition(new HudPosition(1f, 1f, 0, 0));
        ConfigBinder.apply(new PhaseConfig(), modules, List.of(spot));
        assertFalse(sample.isEnabled());
        assertTrue(sample.flag.on());
        assertEquals(4, spot.position().ox);
    }

    @Test
    void absolutePositionResolvesBack() {
        HudPosition pos = HudPosition.fromAbsolute(300, 200, 40, 16, 320, 240);
        assertEquals(1f, pos.ax);
        assertEquals(1f, pos.ay);
        assertEquals(280, pos.resolveX(320, 40));
        assertEquals(200, pos.resolveY(240, 16));
    }

    @Test
    void positionStaysOnScreenAfterResize() {
        HudPosition pos = HudPosition.fromAbsolute(600, 10, 50, 16, 640, 360);
        assertEquals(1f, pos.ax);
        assertEquals(270, pos.resolveX(320, 50));
        assertEquals(10, pos.resolveY(240, 16));
    }
}
