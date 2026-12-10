package dev.phasecore.engine;

import dev.phasecore.engine.GraphicsEngine.DeferOption;
import dev.phasecore.engine.GraphicsEngine.Preset;
import dev.phasecore.engine.GraphicsEngine.QualityLevel;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EngineAdaptersTest {
    @BeforeEach
    void reset() {
        GraphicsEngine.resetFallbackForTests();
    }

    @Test
    void graphicsFallbackWorksWithoutOptionalMods() {
        assertFalse(GraphicsEngine.hasChunkEngine());
        assertFalse(GraphicsEngine.hasDetailEngine());
        assertFalse(GraphicsEngine.hasEntityCullingEngine());
        assertTrue(GraphicsEngine.maxChunkThreads() >= 1);

        GraphicsEngine.applyPreset(null, null, Preset.MAX_FPS);
        assertEquals(Preset.MAX_FPS, GraphicsEngine.activePreset(null));
        assertEquals(QualityLevel.FAST, GraphicsEngine.getWeatherQuality(null));
        assertEquals(QualityLevel.FAST, GraphicsEngine.getLeavesQuality(null));
        assertFalse(GraphicsEngine.isVignette(null));
        assertFalse(GraphicsEngine.isWaterLavaAnimations());
        assertTrue(GraphicsEngine.isFirePortalAnimations(), "fire and portals stay animated for gameplay");
        assertFalse(GraphicsEngine.isBlockAnimations());
        assertFalse(GraphicsEngine.isRainSplash(null));
        assertFalse(GraphicsEngine.isBlockParticles());
        assertTrue(GraphicsEngine.isAnimateOnlyVisible());
        assertTrue(GraphicsEngine.isBlockFaceCulling());
        assertTrue(GraphicsEngine.isFogOcclusion());
        assertTrue(GraphicsEngine.isEntityCulling());

        GraphicsEngine.applyPreset(null, null, Preset.QUALITY);
        assertEquals(Preset.QUALITY, GraphicsEngine.activePreset(null));
        assertEquals(QualityLevel.FANCY, GraphicsEngine.getWeatherQuality(null));
        assertEquals(DeferOption.ONE_FRAME, GraphicsEngine.getDeferMode(null));
        assertTrue(GraphicsEngine.isVignette(null));
        assertTrue(GraphicsEngine.isWaterLavaAnimations());
        assertTrue(GraphicsEngine.isBlockAnimations());
        assertTrue(GraphicsEngine.isBlockParticles());

        GraphicsEngine.setChunkThreads(null, 999);
        assertEquals(GraphicsEngine.maxChunkThreads(), GraphicsEngine.getChunkThreads());
        GraphicsEngine.setChunkThreads(null, -5);
        assertEquals(0, GraphicsEngine.getChunkThreads());

        GraphicsEngine.setFogDistance(64);
        assertEquals(32, GraphicsEngine.getFogDistance());
        GraphicsEngine.setFogDistance(-10);
        assertEquals(-1, GraphicsEngine.getFogDistance());

        GraphicsEngine.setBlockFaceCulling(null, false);
        assertFalse(GraphicsEngine.isBlockFaceCulling());
        GraphicsEngine.setFogOcclusion(null, false);
        assertFalse(GraphicsEngine.isFogOcclusion());
        GraphicsEngine.setEntityCulling(null, false);
        assertFalse(GraphicsEngine.isEntityCulling());
        assertEquals(-1, GraphicsEngine.skippedEntitiesCount());
    }

    @Test
    void shaderEngineFallbackAndDirectoryScannerWorkSafely(@TempDir Path dir) throws Exception {
        assertFalse(ShaderEngine.available());
        assertFalse(ShaderEngine.areShadersEnabled());
        assertEquals("", ShaderEngine.currentPackName());
        assertFalse(ShaderEngine.hasActivePack());
        assertFalse(ShaderEngine.apply(true, "DemoPack.zip").ok());
        assertFalse(ShaderEngine.openPackSettings(null, null));

        Path packs = ShaderEngine.ensureShaderpacksDir(dir);
        assertTrue(Files.isDirectory(packs));

        Files.writeString(packs.resolve("ComplementaryReimagined_r5.6.zip"), "zip");
        Files.writeString(packs.resolve("BSL_v8.4.ZIP"), "zip");
        Files.writeString(packs.resolve("Disabled.zip.disabled"), "off");
        Files.writeString(packs.resolve(".temp.zip"), "hidden");
        Files.writeString(packs.resolve("notes.txt"), "text");
        Files.createDirectories(packs.resolve("FolderShader").resolve("shaders"));
        Files.createDirectories(packs.resolve("PlainFolder"));

        List<String> found = ShaderEngine.scanShaderpacksDir(packs);
        assertEquals(List.of("BSL_v8.4.ZIP", "ComplementaryReimagined_r5.6.zip", "FolderShader"), found);
        assertEquals(found, ShaderEngine.listPacks(dir));
        assertEquals("BSL_v8.4", ShaderEngine.cleanDisplayName("BSL_v8.4.ZIP"));
        assertEquals("FolderShader", ShaderEngine.cleanDisplayName("FolderShader"));
    }
}
