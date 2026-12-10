package dev.phasecore.skin;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.phasecore.config.ConfigBinder;
import dev.phasecore.config.PhaseConfig;
import dev.phasecore.module.ModuleManager;
import dev.phasecore.visual.Mascot;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The mascot of skin.json: read safely, written back without losing the launcher's other fields. */
class SkinMascotTest {
    private static final String LAUNCHER = "{\"mode\":\"mojang\",\"nick\":\"Notch\",\"filePath\":\"\",\"slim\":true,"
            + "\"cachedTexturePath\":\"C:\\\\skins\\\\a.png\",\"capePath\":\"\",\"mascot\":\"sputnik\","
            + "\"futureField\":{\"x\":1},\"note\":\"kept\"}";

    @Test
    void aFileThatCantBeReadIsNeverOverwritten(@TempDir Path dir) throws Exception {
        Path big = dir.resolve("skin.json");
        String huge = LAUNCHER.substring(0, LAUNCHER.length() - 1) + ",\"pad\":\"" + "x".repeat(70 * 1024) + "\"}";
        Files.writeString(big, huge, StandardCharsets.UTF_8);
        assertThrows(java.io.IOException.class, () -> SkinSettingsIO.writeMascot(big, "ice"));
        assertThrows(java.io.IOException.class,
                () -> SkinSettingsIO.write(big, SkinSettingsIO.parse(LAUNCHER).orElseThrow()));
        assertEquals(huge, Files.readString(big), "an oversized file stays as it was");
        Path folder = dir.resolve("folder.json");
        Files.createDirectory(folder);
        assertThrows(java.io.IOException.class, () -> SkinSettingsIO.writeMascot(folder, "ice"));
        assertTrue(Files.isDirectory(folder), "not a regular file: nothing is written");
    }

    @Test
    void readsTheMascotAndFallsBackToNone() {
        assertEquals("sputnik", SkinSettingsIO.parse(LAUNCHER).orElseThrow().mascot);
        assertEquals("none", SkinSettingsIO.parse("{\"mode\":\"file\"}").orElseThrow().mascot, "no field");
        assertEquals("none", SkinSettingsIO.parse("{\"mascot\":\"dragon\"}").orElseThrow().mascot, "not in the contract");
        assertEquals("none", SkinSettingsIO.parse("{\"mascot\":\"ICE\"}").orElseThrow().mascot, "ids are lower case");
        SkinSettings odd = SkinSettingsIO.parse("{\"nick\":\"Alex\",\"mascot\":{\"id\":\"ice\"}}").orElseThrow();
        assertEquals("none", odd.mascot, "a mascot of the wrong type");
        assertEquals("Alex", odd.nick, "and it costs nothing else");
        assertEquals("none", SkinSettingsIO.parse("{\"mascot\":null}").orElseThrow().mascot);
    }

    @Test
    void writingTheMascotKeepsEveryOtherField(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("skin.json");
        Files.writeString(file, LAUNCHER, StandardCharsets.UTF_8);
        assertTrue(SkinSettingsIO.writeMascot(file, "ember"));
        JsonObject o = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
        assertEquals("ember", o.get("mascot").getAsString());
        assertEquals("Notch", o.get("nick").getAsString());
        assertEquals("mojang", o.get("mode").getAsString());
        assertTrue(o.get("slim").getAsBoolean());
        assertEquals("C:\\skins\\a.png", o.get("cachedTexturePath").getAsString());
        assertEquals(1, o.getAsJsonObject("futureField").get("x").getAsInt(), "unknown fields stay");
        assertEquals("kept", o.get("note").getAsString());
        assertFalse(Files.exists(dir.resolve("skin.json.tmp")), "written through a rename");
    }

    @Test
    void badMascotsAreNeverWritten(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("skin.json");
        Files.writeString(file, LAUNCHER, StandardCharsets.UTF_8);
        for (String bad : new String[]{"dragon", "", "Sputnik", null, "../ice"}) {
            assertFalse(SkinSettingsIO.writeMascot(file, bad), String.valueOf(bad));
            assertNull(SkinSettingsIO.withMascot(LAUNCHER, bad));
        }
        assertEquals(LAUNCHER, Files.readString(file), "the file is untouched");
        Path missing = dir.resolve("new.json");
        assertTrue(SkinSettingsIO.writeMascot(missing, "ice"), "a missing file gets just the mascot");
        assertEquals("ice", SkinSettingsIO.read(missing).orElseThrow().mascot);
    }

    @Test
    void theWardrobeKeepsTheMascotAndUnknownFields(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("skin.json");
        Files.writeString(file, LAUNCHER, StandardCharsets.UTF_8);
        SkinSettings next = SkinSettingsIO.read(file).orElseThrow();
        next.capePath = "C:\\capes\\crescent.png";
        SkinSettingsIO.write(file, next);
        JsonObject o = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
        assertEquals("sputnik", o.get("mascot").getAsString());
        assertEquals("C:\\capes\\crescent.png", o.get("capePath").getAsString());
        assertEquals("kept", o.get("note").getAsString());
    }

    @Test
    void configsNeitherStoreNorLoadTheMascot() {
        ModuleManager modules = new ModuleManager();
        Mascot mascot = modules.register(new Mascot());
        mascot.kind.set("ice");
        PhaseConfig captured = ConfigBinder.capture(new PhaseConfig(), modules, java.util.List.of());
        assertNull(captured.modules.get("mascot").settings.get("mascot"), "skin.json keeps it, not config.json");
        assertTrue(captured.modules.get("mascot").settings.containsKey("mascot_size"));
        ConfigBinder.apply(new PhaseConfig(), modules, java.util.List.of());
        assertEquals("ice", mascot.chosen(), "switching configs leaves the shared choice alone");
        assertTrue(mascot.enabledByDefault());
    }
}
