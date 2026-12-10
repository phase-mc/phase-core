package dev.phasecore.module;

import dev.phasecore.module.impl.HitColorModule;
import dev.phasecore.module.impl.SimpleModules;
import dev.phasecore.module.preset.VisualStyle;
import dev.phasecore.module.setting.Setting;
import dev.phasecore.visual.Ambient;
import dev.phasecore.visual.BlockOverlay;
import dev.phasecore.visual.ChinaHat;
import dev.phasecore.visual.FogLight;
import dev.phasecore.visual.JumpCircles;
import dev.phasecore.visual.Trails;
import dev.phasecore.visual.Crosshair;
import dev.phasecore.visual.GlassHud;
import dev.phasecore.visual.HitEffects;
import dev.phasecore.visual.HitParticles;
import dev.phasecore.visual.Nametags;
import dev.phasecore.visual.PhaseIsland;
import dev.phasecore.visual.SmoothUi;
import dev.phasecore.visual.TargetHud;
import dev.phasecore.visual.TargetRender;
import dev.phasecore.visual.TotemPops;
import dev.phasecore.visual.ViewModel;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VisualStyleTest {
    private static ModuleManager visuals() {
        ModuleManager m = new ModuleManager();
        m.register(new Crosshair());
        m.register(new TargetHud());
        m.register(new TargetRender());
        m.register(new HitEffects());
        m.register(new HitParticles());
        m.register(new HitColorModule());
        m.register(new TotemPops());
        m.register(new ViewModel());
        m.register(new SimpleModules.CleanView());
        m.register(new ChinaHat());
        m.register(new Trails());
        m.register(new JumpCircles());
        m.register(new BlockOverlay());
        m.register(new SimpleModules.Atmosphere());
        m.register(new FogLight());
        m.register(new Ambient());
        m.register(new Nametags());
        m.register(new PhaseIsland());
        m.register(new GlassHud());
        m.register(new SmoothUi());
        return m;
    }

    private static Map<String, String> snapshot(ModuleManager modules) {
        Map<String, String> out = new HashMap<>();
        for (Module m : modules.all()) {
            out.put(m.id(), Boolean.toString(m.isEnabled()));
            for (Setting<?> s : m.settings()) {
                out.put(m.id() + "." + s.id(), s.toJson().toString());
            }
        }
        return out;
    }

    @Test
    void theTestCoversEveryVisualModule() {
        assertEquals(ModuleIds.VISUALS, visuals().all().stream().map(Module::id).toList());
    }

    /** Applying a style and asking for the active one agree: every named setting exists and takes its value. */
    @Test
    void everyStyleIsRecognisedAfterItIsApplied() {
        ModuleManager modules = visuals();
        for (VisualStyle style : VisualStyle.ALL) {
            style.values().forEach((module, values) -> values.keySet().forEach(id -> assertNotNull(
                    modules.find(module).orElseThrow().settings().stream().filter(s -> s.id().equals(id)).findFirst().orElse(null),
                    style.id() + ": " + module + "." + id)));
            style.apply(modules);
            assertEquals(List.of(style), VisualStyle.ALL.stream().filter(s -> s.matches(modules)).toList());
        }
    }

    @Test
    void likeTheGameTurnsEverythingOff() {
        ModuleManager modules = visuals();
        VisualStyle.ALL.stream().filter(s -> s.id().equals("vanilla")).findFirst().orElseThrow().apply(modules);
        assertTrue(modules.all().stream().noneMatch(Module::isEnabled));
    }

    @Test
    void snapshotBringsThePlayersOwnLookBack() {
        ModuleManager modules = visuals();
        Module crosshair = modules.find(ModuleIds.CROSSHAIR).orElseThrow();
        crosshair.setEnabled(true);
        crosshair.settings().stream().filter(s -> s.id().equals("crosshair_size")).findFirst().orElseThrow()
                .load(new com.google.gson.JsonPrimitive(7f));
        Map<String, String> before = snapshot(modules);
        VisualStyle.Snapshot own = new VisualStyle.Snapshot(modules);
        VisualStyle.ALL.getFirst().apply(modules);
        assertFalse(before.equals(snapshot(modules)));
        own.restore(modules);
        assertEquals(before, snapshot(modules));
    }
}
