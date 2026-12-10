package dev.phasecore.engine;

import dev.phasecore.engine.GraphicsEngine.DeferOption;
import dev.phasecore.engine.GraphicsEngine.Preset;
import dev.phasecore.engine.GraphicsEngine.QualityLevel;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The Max FPS · Balanced · Quality matrix, and what a preset may never touch. */
class PresetSpecTest {
    /** Records every preset write as name → value. */
    private static Map<String, Object> applied(Preset preset, int maxDistance) {
        Map<String, Object> out = new LinkedHashMap<>();
        PresetSpec.Target target = (PresetSpec.Target) Proxy.newProxyInstance(PresetSpec.Target.class.getClassLoader(),
                new Class<?>[]{PresetSpec.Target.class}, (proxy, method, args) -> {
                    out.put(method.getName(), args[0]);
                    return null;
                });
        PresetSpec.of(preset).apply(target, maxDistance);
        return out;
    }

    @Test
    void maxFpsMatchesTheMatrix() {
        Map<String, Object> m = applied(Preset.MAX_FPS, 32);
        assertEquals(8, m.get("renderDistance"));
        assertEquals(6, m.get("simulationDistance"));
        assertEquals(0.75, m.get("entityDistance"));
        assertEquals(false, m.get("graphics"));
        assertEquals(false, m.get("smoothLighting"));
        assertEquals(PresetSpec.CLOUDS_OFF, m.get("clouds"));
        assertEquals(QualityLevel.FAST, m.get("weatherQuality"));
        assertEquals(QualityLevel.FAST, m.get("leavesQuality"));
        assertEquals(PresetSpec.PARTICLES_MINIMAL, m.get("particles"));
        assertEquals(false, m.get("rainSplash"));
        assertEquals(false, m.get("blockParticles"));
        assertEquals(false, m.get("entityShadows"));
        assertEquals(false, m.get("vignette"));
        assertEquals(0, m.get("biomeBlend"));
        assertEquals(0, m.get("mipmaps"));
        assertEquals(DeferOption.ALWAYS, m.get("chunkUpdates"));
        assertEquals(false, m.get("waterLavaAnimations"));
        assertEquals(false, m.get("blockAnimations"));
        assertEquals(true, m.get("firePortalAnimations"), "fire and portals stay on for gameplay");
    }

    @Test
    void balancedMatchesTheMatrix() {
        Map<String, Object> m = applied(Preset.BALANCED, 32);
        assertEquals(12, m.get("renderDistance"));
        assertEquals(10, m.get("simulationDistance"));
        assertEquals(1.0, m.get("entityDistance"));
        assertEquals(true, m.get("graphics"));
        assertEquals(true, m.get("smoothLighting"));
        assertEquals(PresetSpec.CLOUDS_FAST, m.get("clouds"));
        assertEquals(QualityLevel.FAST, m.get("weatherQuality"));
        assertEquals(QualityLevel.FAST, m.get("leavesQuality"));
        assertEquals(PresetSpec.PARTICLES_DECREASED, m.get("particles"));
        assertEquals(true, m.get("rainSplash"));
        assertEquals(true, m.get("blockParticles"));
        assertEquals(true, m.get("entityShadows"));
        assertEquals(false, m.get("vignette"));
        assertEquals(1, m.get("biomeBlend"), "3×3");
        assertEquals(4, m.get("mipmaps"));
        assertEquals(DeferOption.ALWAYS, m.get("chunkUpdates"));
        assertEquals(true, m.get("waterLavaAnimations"));
        assertEquals(true, m.get("blockAnimations"));
        assertEquals(true, m.get("firePortalAnimations"));
    }

    @Test
    void qualityMatchesTheMatrix() {
        Map<String, Object> m = applied(Preset.QUALITY, 32);
        assertEquals(20, m.get("renderDistance"));
        assertEquals(12, m.get("simulationDistance"));
        assertEquals(1.5, m.get("entityDistance"));
        assertEquals(true, m.get("graphics"));
        assertEquals(true, m.get("smoothLighting"));
        assertEquals(PresetSpec.CLOUDS_FANCY, m.get("clouds"));
        assertEquals(QualityLevel.FANCY, m.get("weatherQuality"));
        assertEquals(QualityLevel.FANCY, m.get("leavesQuality"));
        assertEquals(PresetSpec.PARTICLES_ALL, m.get("particles"));
        assertEquals(true, m.get("rainSplash"));
        assertEquals(true, m.get("blockParticles"));
        assertEquals(true, m.get("entityShadows"));
        assertEquals(true, m.get("vignette"));
        assertEquals(3, m.get("biomeBlend"), "7×7");
        assertEquals(4, m.get("mipmaps"));
        assertEquals(DeferOption.ONE_FRAME, m.get("chunkUpdates"), "«Рядом»");
        assertEquals(true, m.get("waterLavaAnimations"));
        assertEquals(true, m.get("blockAnimations"));
    }

    @Test
    void freeOptimisationsAndAnimationsStayOnInEveryPreset() {
        for (Preset p : Preset.values()) {
            Map<String, Object> m = applied(p, 32);
            for (String key : new String[]{"faceCulling", "fogOcclusion", "entityCulling", "animateOnlyVisible", "allAnimations"}) {
                assertEquals(true, m.get(key), p + " " + key);
            }
        }
    }

    @Test
    void presetsCanNeverReachPersonalSettings() {
        Set<String> writes = Arrays.stream(PresetSpec.Target.class.getMethods()).map(Method::getName)
                .map(n -> n.toLowerCase(Locale.ROOT)).collect(Collectors.toSet());
        for (String personal : new String[]{"fov", "gamma", "brightness", "guiscale", "fullscreen", "vsync", "maxfps",
                "framerate", "sensitivity", "rawinput", "mouse"}) {
            assertTrue(writes.stream().noneMatch(w -> w.contains(personal)), "presets must not write " + personal);
        }
        for (Preset p : Preset.values()) {
            Map<String, Object> m = applied(p, 32);
            assertEquals(writes.size(), m.size(), p + " writes every graphics value it owns");
        }
    }

    @Test
    void distancesRespectTheMachineCap() {
        Map<String, Object> m = applied(Preset.QUALITY, 16);
        assertEquals(16, m.get("renderDistance"));
        assertEquals(12, m.get("simulationDistance"));
        assertTrue(PresetSpec.of(Preset.QUALITY).matches(16, 16, true, true, PresetSpec.CLOUDS_FANCY,
                PresetSpec.PARTICLES_ALL, true, 3));
    }

    @Test
    void activePresetIsRecognisedFromVanillaValues() {
        PresetSpec balanced = PresetSpec.of(Preset.BALANCED);
        assertTrue(balanced.matches(12, 32, true, true, PresetSpec.CLOUDS_FAST, PresetSpec.PARTICLES_DECREASED, true, 1));
        assertFalse(balanced.matches(12, 32, true, true, PresetSpec.CLOUDS_FAST, PresetSpec.PARTICLES_DECREASED, true, 2));
        assertFalse(PresetSpec.of(Preset.MAX_FPS).matches(12, 32, true, true, PresetSpec.CLOUDS_FAST,
                PresetSpec.PARTICLES_DECREASED, true, 1));
    }
}
