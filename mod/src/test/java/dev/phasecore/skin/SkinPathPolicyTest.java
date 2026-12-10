package dev.phasecore.skin;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SkinPathPolicyTest {
    private static byte[] png(int w, int h) {
        byte[] b = new byte[33];
        byte[] sig = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'};
        System.arraycopy(sig, 0, b, 0, 8);
        b[11] = 13;
        b[12] = 'I';
        b[13] = 'H';
        b[14] = 'D';
        b[15] = 'R';
        b[16] = (byte) (w >>> 24);
        b[17] = (byte) (w >>> 16);
        b[18] = (byte) (w >>> 8);
        b[19] = (byte) w;
        b[20] = (byte) (h >>> 24);
        b[21] = (byte) (h >>> 16);
        b[22] = (byte) (h >>> 8);
        b[23] = (byte) h;
        return b;
    }

    @Test
    void launcherLayoutIsRecognised(@TempDir Path data) {
        assertEquals(data.toAbsolutePath().normalize(), SkinPathPolicy.launcherDataDir(data.resolve("game")).orElseThrow());
        assertEquals(data.toAbsolutePath().normalize(),
                SkinPathPolicy.launcherDataDir(data.resolve("profiles").resolve("pvp-2")).orElseThrow());
        assertTrue(SkinPathPolicy.launcherDataDir(data.resolve("profiles").resolve("Bad Name")).isEmpty());
        assertTrue(SkinPathPolicy.launcherDataDir(data.resolve("run")).isEmpty());
    }

    @Test
    void onlyPngInsideAllowedFoldersPass(@TempDir Path data) throws Exception {
        Path game = data.resolve("profiles").resolve("main");
        Files.createDirectories(game);
        Path skins = Files.createDirectories(data.resolve("skins"));
        Path capes = Files.createDirectories(data.resolve("capes"));
        Path skin = Files.write(skins.resolve("ab12.png"), png(64, 64));
        Path cape = Files.write(capes.resolve("crescent.png"), png(64, 32));
        Path outside = Files.write(data.resolve("secret.png"), png(64, 64));
        Path notPng = Files.write(skins.resolve("notes.txt"), new byte[]{1, 2, 3});
        SkinPathPolicy policy = new SkinPathPolicy(game);

        assertTrue(policy.resolve(skin.toString(), SkinPathPolicy.Kind.SKIN).isPresent());
        assertTrue(policy.resolve(cape.toString(), SkinPathPolicy.Kind.CAPE).isPresent());
        // a skin path may not point into the capes folder and the other way round
        assertTrue(policy.resolve(cape.toString(), SkinPathPolicy.Kind.SKIN).isEmpty());
        assertTrue(policy.resolve(outside.toString(), SkinPathPolicy.Kind.SKIN).isEmpty());
        assertTrue(policy.resolve(notPng.toString(), SkinPathPolicy.Kind.SKIN).isEmpty());
        // traversal that escapes the folder
        String traversal = skins + java.io.File.separator + ".." + java.io.File.separator + "secret.png";
        assertTrue(policy.resolve(traversal, SkinPathPolicy.Kind.SKIN).isEmpty());
        // relative paths, empty values, missing files
        assertTrue(policy.resolve("skins/ab12.png", SkinPathPolicy.Kind.SKIN).isEmpty());
        assertTrue(policy.resolve("", SkinPathPolicy.Kind.SKIN).isEmpty());
        assertTrue(policy.resolve(skins.resolve("missing.png").toString(), SkinPathPolicy.Kind.SKIN).isEmpty());
        assertTrue(policy.resolve("C:\\bad\0name.png", SkinPathPolicy.Kind.SKIN).isEmpty());
    }

    @Test
    void ownFoldersWorkWithoutLauncher(@TempDir Path dir) throws Exception {
        Path game = Files.createDirectories(dir.resolve("run"));
        Path own = Files.createDirectories(game.resolve("config").resolve("phase-core").resolve("capes"));
        Path cape = Files.write(own.resolve("eclipse.png"), png(128, 64));
        SkinPathPolicy policy = new SkinPathPolicy(game);
        assertTrue(policy.launcherData().isEmpty());
        assertTrue(policy.resolve(cape.toString(), SkinPathPolicy.Kind.CAPE).isPresent());
    }

    @Test
    void pngHeaderAndSizes() {
        PngInfo info = PngInfo.parse(png(64, 32)).orElseThrow();
        assertEquals(64, info.width);
        assertEquals(32, info.height);
        assertTrue(PngInfo.parse(new byte[]{1, 2, 3}).isEmpty());
        assertTrue(PngInfo.parse(png(0, 10)).isEmpty());
        assertTrue(PngInfo.validSkin(64, 64));
        assertFalse(PngInfo.validSkin(64, 32));
        assertTrue(PngInfo.validCape(64, 32));
        assertTrue(PngInfo.validCape(512, 256));
        assertFalse(PngInfo.validCape(1024, 512));
        assertFalse(PngInfo.validCape(64, 64));
    }

    @Test
    void skinJsonRoundTrip(@TempDir Path dir) throws Exception {
        SkinSettings s = new SkinSettings();
        s.mode = SkinSettings.MODE_MOJANG;
        s.nick = "Notch";
        s.slim = true;
        s.cachedTexturePath = "C:\\data\\skins\\ab12.png";
        s.capePath = "C:\\data\\capes\\crescent.png";
        Path file = dir.resolve("skin.json");
        SkinSettingsIO.write(file, s);
        SkinSettings read = SkinSettingsIO.read(file).orElseThrow();
        assertEquals("mojang", read.mode);
        assertEquals("Notch", read.nick);
        assertTrue(read.slim);
        assertEquals(s.cachedTexturePath, read.cachedTexturePath);
        assertEquals(s.capePath, read.capePath);
        String text = Files.readString(file);
        assertTrue(text.contains("\"cachedTexturePath\"") && text.contains("\"capePath\"") && text.contains("\"filePath\""));
    }

    @Test
    void partialSkinJsonIsSanitized() {
        SkinSettings read = SkinSettingsIO.parse("{\"mode\":\"weird\",\"capePath\":null}").orElseThrow();
        assertEquals(SkinSettings.MODE_FILE, read.mode);
        assertEquals("", read.capePath);
        assertFalse(read.hasSkin());
        assertTrue(SkinSettingsIO.parse("{broken").isEmpty());
    }

    @Test
    void launcherLibraryIsReadDefensively() {
        LauncherLibrary.Skins skins = LauncherLibrary.parseSkins("{\"skins\":["
                + "{\"id\":\"ab12\",\"name\":\"Main\\u00a7c\",\"source\":\"mojang\",\"nick\":\"Notch\",\"slim\":true},"
                + "{\"id\":\"../../x\",\"name\":\"evil\",\"source\":\"file\"},"
                + "{\"id\":\"cd34\",\"name\":\"\",\"source\":\"other\"}],\"activeId\":\"ab12\"}");
        assertEquals(2, skins.skins().size());
        assertEquals("Main", skins.skins().get(0).name());
        assertTrue(skins.skins().get(0).slim());
        assertEquals("cd34", skins.skins().get(1).name());
        assertEquals("file", skins.skins().get(1).source());
        assertEquals("ab12", skins.activeId());

        LauncherLibrary.Capes capes = LauncherLibrary.parseCapes("{\"custom\":[{\"id\":\"crescent\",\"name\":\"x\"},"
                + "{\"id\":\"my-cape\",\"name\":\"Mine\"}],\"activeId\":\"BAD ID\"}");
        assertEquals(1, capes.custom().size());
        assertEquals("my-cape", capes.custom().get(0).id());
        assertEquals(null, capes.activeId());
        assertTrue(LauncherLibrary.parseSkins("not json").skins().isEmpty());
    }
}
