package dev.phasecore.ui.settings;

import dev.phasecore.Features;
import dev.phasecore.engine.GraphicsEngine;
import dev.phasecore.engine.GraphicsEngine.DeferOption;
import dev.phasecore.engine.GraphicsEngine.Preset;
import dev.phasecore.engine.GraphicsEngine.QualityLevel;
import dev.phasecore.module.Module;
import dev.phasecore.ui.KeyLabels;
import dev.phasecore.ui.Ui;
import dev.phasecore.ui.W;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.core.ThemeAccent;
import dev.phasecore.ui.render.FontTiers.Weight;
import dev.phasecore.ui.render.Gfx;
import dev.phasecore.ui.render.Icons;
import dev.phasecore.ui.render.Icons.Icon;
import dev.phasecore.ui.render.Txt;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.hud.ChatHud;
import net.minecraft.client.option.AttackIndicator;
import net.minecraft.client.option.CloudRenderMode;
import net.minecraft.client.option.GameOptions;
import net.minecraft.client.option.GraphicsMode;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.option.ParticlesMode;
import net.minecraft.client.util.InputUtil;
import net.minecraft.entity.player.PlayerModelPart;
import net.minecraft.network.message.ChatVisibility;
import net.minecraft.sound.SoundCategory;
import net.minecraft.text.Text;
import net.minecraft.util.Arm;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Contents of every settings page. Game pages read and write the real game and optimization options. */
final class Pages {
    /** Sound categories in the order of the vanilla sound screen; MASTER is drawn on its own. */
    static final SoundCategory[] SOUNDS = {SoundCategory.MUSIC, SoundCategory.RECORDS, SoundCategory.WEATHER,
            SoundCategory.BLOCKS, SoundCategory.HOSTILE, SoundCategory.NEUTRAL, SoundCategory.PLAYERS, SoundCategory.AMBIENT,
            SoundCategory.VOICE};
    static final PlayerModelPart[] PARTS = {PlayerModelPart.CAPE, PlayerModelPart.JACKET, PlayerModelPart.LEFT_SLEEVE,
            PlayerModelPart.RIGHT_SLEEVE, PlayerModelPart.LEFT_PANTS_LEG, PlayerModelPart.RIGHT_PANTS_LEG, PlayerModelPart.HAT};

    private Pages() {
    }

    static String tr(String key, Object... args) {
        return Txt.tr("phase-core.opt." + key, args);
    }

    private static String[] trs(String... keys) {
        String[] out = new String[keys.length];
        for (int i = 0; i < keys.length; i++) {
            out[i] = tr(keys[i]);
        }
        return out;
    }

    static String pct(double v) {
        return Math.round(v * 100) + "%";
    }

    private static String offOr(double v, String text) {
        return v <= 0.0001 ? tr("value.off") : text;
    }

    /** Builds a page; {@code tab} is the Video sub tab. With {@code search} only rows matter. */
    static void build(SettingsScreen s, Form f, Page page, int tab, boolean search) {
        MinecraftClient mc = s.mc();
        GameOptions o = mc.options;
        switch (page) {
            case VIDEO -> video(s, f, o, tab, search);
            case SHADERS -> shaders(s, f, search);
            case SOUND -> sound(f, o);
            case CONTROLS -> controls(s, f, o, search);
            case SKIN -> skin(s, f, o);
            case LANGUAGE -> {
                if (!search) {
                    f.block(s.languages);
                }
            }
            case CHAT -> chat(f, o);
            case PACKS -> {
                if (!search) {
                    f.block(s.packs);
                }
            }
            default -> PhasePages.build(s, f, page, search);
        }
    }

    // ---- video (Phase Graphics) -----------------------------------------------------------------

    private static int maxDistance() {
        return Runtime.getRuntime().maxMemory() >= 1_000_000_000L ? 32 : 16;
    }

    private static void video(SettingsScreen s, Form f, GameOptions o, int tab, boolean search) {
        MinecraftClient mc = s.mc();
        if (!search && tab == 0) {
            f.titledBlock(Txt.tr("phase-core.settings.video.presets"), new PresetStrip(s));
        }
        if (tab == 0) {
            f.section(tr("section.display"));
            f.slider("video.fov", tr("fov"), 30, 110, 1, () -> o.getFov().getValue(), v -> o.getFov().setValue((int) Math.round(v)),
                    v -> {
                        int n = (int) Math.round(v);
                        return n == 70 ? tr("fov.normal") : n >= 110 ? tr("fov.quake_pro") : Integer.toString(n);
                    }, true).hint(tr("fov.hint")).context("fov video видео quake pro");
            int guiMax = Math.max(1, mc.getWindow().calculateScaleFactor(0, mc.forcesUnicodeFont()));
            f.slider("video.gui_scale", tr("gui_scale"), 0, guiMax, 1, () -> Math.min(guiMax, o.getGuiScale().getValue()),
                    v -> o.getGuiScale().setValue((int) Math.round(v)),
                    v -> Math.round(v) == 0 ? tr("gui_scale.auto") : "×" + Math.round(v), false)
                    .hint(tr("gui_scale.hint")).context("gui scale hud масштаб интерфейс");
            f.slider("video.gamma", tr("brightness"), 0, 1, 0.01, () -> o.getGamma().getValue(), v -> o.getGamma().setValue(v),
                    v -> v <= 0.001 ? tr("brightness.moody") : v >= 0.999 ? tr("brightness.bright") : pct(v), true)
                    .hint(tr("brightness.hint"));
            f.slider("video.max_fps", tr("max_fps"), 10, 260, 10, () -> o.getMaxFps().getValue(),
                    v -> o.getMaxFps().setValue((int) Math.round(v)),
                    v -> Math.round(v) >= 260 ? tr("max_fps.unlimited") : tr("unit.fps", Math.round(v)), true)
                    .hint(tr("max_fps.hint"));
            f.toggle("video.vsync", tr("vsync"), () -> o.getEnableVsync().getValue(), v -> o.getEnableVsync().setValue(v))
                    .hint(tr("vsync.hint"));
            f.toggle("video.fullscreen", tr("fullscreen"), () -> o.getFullscreen().getValue(), v -> o.getFullscreen().setValue(v))
                    .hint(tr("fullscreen.hint"));

            f.section(tr("section.world"));
            int max = maxDistance();
            f.slider("video.render_distance", tr("render_distance"), 2, max, 1, () -> o.getViewDistance().getValue(),
                    v -> o.getViewDistance().setValue((int) Math.round(v)), v -> tr("unit.chunks", Math.round(v)), false)
                    .hint(tr("render_distance.hint"));
            f.slider("video.simulation_distance", tr("simulation_distance"), 5, max, 1, () -> o.getSimulationDistance().getValue(),
                    v -> o.getSimulationDistance().setValue((int) Math.round(v)), v -> tr("unit.chunks", Math.round(v)), false)
                    .hint(tr("simulation_distance.hint"));
            f.toggle("video.bob", tr("view_bobbing"), () -> o.getBobView().getValue(), v -> o.getBobView().setValue(v))
                    .hint(tr("view_bobbing.hint"));
            f.choice("video.attack", tr("attack_indicator"), trs("attack.off", "attack.crosshair", "attack.hotbar"),
                    () -> o.getAttackIndicator().getValue().ordinal(),
                    i -> o.getAttackIndicator().setValue(AttackIndicator.values()[i])).hint(tr("attack_indicator.hint"));
            f.toggle("video.autosave", tr("autosave_indicator"), () -> o.getShowAutosaveIndicator().getValue(),
                    v -> o.getShowAutosaveIndicator().setValue(v)).hint(tr("autosave_indicator.hint"));
            f.slider("video.menu_blur", tr("menu_blur"), 0, 10, 1, () -> o.getMenuBackgroundBlurriness().getValue(),
                    v -> o.getMenuBackgroundBlurriness().setValue((int) Math.round(v)),
                    v -> offOr(v, Integer.toString((int) Math.round(v))), true).hint(tr("menu_blur.hint"));
        } else if (tab == 1) {
            f.section(tr("section.graphics"));
            boolean fabulous = !mc.getVideoWarningManager().hasCancelledAfterWarning();
            String[] modes = fabulous ? trs("graphics.fast", "graphics.fancy", "graphics.fabulous") : trs("graphics.fast", "graphics.fancy");
            f.choice("video.graphics", tr("graphics"), modes, () -> Math.min(modes.length - 1, o.getGraphicsMode().getValue().getId()),
                    i -> setGraphics(s, GraphicsMode.byId(i))).hint(tr("graphics.hint"));
            f.toggle("video.ao", tr("smooth_lighting"), () -> o.getAo().getValue(), v -> {
                o.getAo().setValue(v);
                GraphicsEngine.reloadWorld(mc);
            });
            f.choice("video.clouds", tr("clouds"), trs("clouds.off", "clouds.fast", "clouds.fancy"),
                    () -> cloudIndex(o.getCloudRenderMode().getValue()), i -> o.getCloudRenderMode().setValue(
                            i == 0 ? CloudRenderMode.OFF : i == 1 ? CloudRenderMode.FAST : CloudRenderMode.FANCY));
            String[] qLevels = trs("quality.fast", "quality.default", "quality.fancy");
            f.choice("video.weather_quality", tr("weather_quality"), qLevels,
                    () -> GraphicsEngine.getWeatherQuality(o).ordinal(),
                    i -> GraphicsEngine.setWeatherQuality(mc, o, QualityLevel.values()[i]));
            f.choice("video.leaves_quality", tr("leaves_quality"), qLevels,
                    () -> GraphicsEngine.getLeavesQuality(o).ordinal(),
                    i -> GraphicsEngine.setLeavesQuality(mc, o, QualityLevel.values()[i]));
            f.toggle("video.shadows", tr("entity_shadows"), () -> o.getEntityShadows().getValue(), v -> o.getEntityShadows().setValue(v));
            f.toggle("video.vignette", tr("vignette"), () -> GraphicsEngine.isVignette(o), v -> GraphicsEngine.setVignette(o, v))
                    .hint(tr("vignette.hint"));

            f.section(tr("section.textures"));
            f.slider("video.mipmaps", tr("mipmaps"), 0, 4, 1, () -> o.getMipmapLevels().getValue(),
                    v -> o.getMipmapLevels().setValue((int) Math.round(v)), v -> offOr(v, Integer.toString((int) Math.round(v))), false)
                    .hint(tr("mipmaps.hint"));
            f.slider("video.biome_blend", tr("biome_blend"), 0, 7, 1, () -> o.getBiomeBlendRadius().getValue(),
                    v -> o.getBiomeBlendRadius().setValue((int) Math.round(v)), v -> {
                        int n = (int) Math.round(v) * 2 + 1;
                        return n <= 1 ? tr("value.off") : n + "×" + n;
                    }, false);
        } else if (tab == 2) {
            f.section(tr("section.chunks"));
            f.choice("video.chunk_updates", tr("chunk_updates"), trs("chunk_updates.threaded", "chunk_updates.semi", "chunk_updates.full"),
                    () -> GraphicsEngine.getDeferMode(o).ordinal(),
                    i -> GraphicsEngine.setDeferMode(mc, o, DeferOption.values()[i]))
                    .hint(tr("chunk_updates.hint"));
            int maxThreads = GraphicsEngine.maxChunkThreads();
            f.slider("video.chunk_threads", tr("chunk_threads"), 0, maxThreads, 1, GraphicsEngine::getChunkThreads,
                    v -> GraphicsEngine.setChunkThreads(mc, (int) Math.round(v)),
                    v -> Math.round(v) == 0 ? tr("chunk_threads.auto") : tr("unit.threads", Math.round(v)), false)
                    .hint(tr("chunk_threads.hint"));
            f.slider("video.entity_distance", tr("entity_distance"), 0.5, 5.0, 0.25, () -> o.getEntityDistanceScaling().getValue(),
                    v -> o.getEntityDistanceScaling().setValue(v), Pages::pct, false).hint(tr("entity_distance.hint"));

            f.section(tr("section.culling"));
            f.toggle("video.face_culling", tr("face_culling"), GraphicsEngine::isBlockFaceCulling,
                    v -> GraphicsEngine.setBlockFaceCulling(mc, v)).hint(tr("face_culling.hint"));
            f.toggle("video.fog_occlusion", tr("fog_occlusion"), GraphicsEngine::isFogOcclusion,
                    v -> GraphicsEngine.setFogOcclusion(mc, v)).hint(tr("fog_occlusion.hint"));
            int skipped = GraphicsEngine.skippedEntitiesCount();
            String ecHint = skipped > 0 ? tr("entity_culling.live", skipped) : tr("entity_culling.hint");
            f.toggle("video.entity_culling", tr("entity_culling"), GraphicsEngine::isEntityCulling,
                    v -> GraphicsEngine.setEntityCulling(mc, v)).hint(ecHint);
            f.toggle("video.tick_culling", tr("tick_culling"), GraphicsEngine::isEntityTickCulling,
                    GraphicsEngine::setEntityTickCulling).hint(tr("tick_culling.hint"));
            f.toggle("video.animate_visible", tr("animate_visible"), GraphicsEngine::isAnimateOnlyVisible,
                    GraphicsEngine::setAnimateOnlyVisible).hint(tr("animate_visible.hint"));

            f.section(tr("section.core"));
            module(f, Features.quiet);
            module(f, Features.fastScreens);
            module(f, Features.cleanView);
        } else {
            f.section(tr("section.effects"));
            f.slider("video.fov_effects", tr("fov_effects"), 0, 1, 0.01, () -> o.getFovEffectScale().getValue(),
                    v -> o.getFovEffectScale().setValue(v), v -> offOr(v, pct(v)), true)
                    .hint(tr("fov_effects.hint")).context("pvp fov effects sprint potions бег зелья");
            f.slider("video.damage_tilt", tr("damage_tilt"), 0, 1, 0.01, () -> o.getDamageTiltStrength().getValue(),
                    v -> o.getDamageTiltStrength().setValue(v), v -> offOr(v, pct(v)), true)
                    .hint(tr("damage_tilt.hint")).context("pvp hurt cam damage tilt урон тряска");
            f.slider("video.distortion", tr("distortion"), 0, 1, 0.01, () -> o.getDistortionEffectScale().getValue(),
                    v -> o.getDistortionEffectScale().setValue(v), v -> offOr(v, pct(v)), true)
                    .hint(tr("distortion.hint")).context("pvp nausea portal distortion тошнота портал");
            f.slider("video.glint", tr("glint"), 0, 1, 0.01, () -> o.getGlintStrength().getValue(),
                    v -> o.getGlintStrength().setValue(v), v -> offOr(v, pct(v)), true).hint(tr("glint.hint"));

            f.section(tr("section.particles_fog"));
            f.choice("video.particles", tr("particles"), trs("particles.all", "particles.decreased", "particles.minimal"),
                    () -> o.getParticles().getValue().getId(), i -> o.getParticles().setValue(ParticlesMode.byId(i)))
                    .hint(tr("particles.hint"));
            f.slider("video.fog_distance", tr("fog_distance"), -1, 32, 1, GraphicsEngine::getFogDistance,
                    v -> GraphicsEngine.setFogDistance((int) Math.round(v)), v -> {
                        int n = (int) Math.round(v);
                        return n < 0 ? tr("value.off") : n == 0 ? tr("fog_distance.default") : tr("unit.chunks", n);
                    }, false).hint(tr("fog_distance.hint"));
            f.toggle("video.rain_splash", tr("rain_splash"), () -> GraphicsEngine.isRainSplash(o),
                    v -> GraphicsEngine.setRainSplash(o, v)).hint(tr("rain_splash.hint"));
            f.toggle("video.block_particles", tr("block_particles"), GraphicsEngine::isBlockParticles,
                    GraphicsEngine::setBlockParticles).hint(tr("block_particles.hint"));

            f.section(tr("section.sky_animations"));
            f.toggle("video.sky_stars", tr("sky_stars"), GraphicsEngine::isSkyAndStars, GraphicsEngine::setSkyAndStars);
            f.toggle("video.sun_moon", tr("sun_moon"), GraphicsEngine::isSunAndMoon, GraphicsEngine::setSunAndMoon);
            f.toggle("video.weather_visuals", tr("weather_visuals"), GraphicsEngine::isWeatherVisuals,
                    GraphicsEngine::setWeatherVisuals);
            f.toggle("video.biome_colors", tr("biome_colors"), () -> GraphicsEngine.isBiomeColors(o),
                    v -> GraphicsEngine.setBiomeColors(mc, o, v));
            f.toggle("video.all_animations", tr("all_animations"), GraphicsEngine::isAllAnimations,
                    v -> GraphicsEngine.setAllAnimations(mc, v));
            f.toggle("video.water_lava_anim", tr("water_lava_anim"), GraphicsEngine::isWaterLavaAnimations,
                    GraphicsEngine::setWaterLavaAnimations);
            f.toggle("video.fire_portal_anim", tr("fire_portal_anim"), GraphicsEngine::isFirePortalAnimations,
                    GraphicsEngine::setFirePortalAnimations);
            f.toggle("video.block_anim", tr("block_anim"), GraphicsEngine::isBlockAnimations,
                    GraphicsEngine::setBlockAnimations);
            f.toggle("video.decor_entities", tr("decor_entities"), GraphicsEngine::isDecorEntities,
                    GraphicsEngine::setDecorEntities).hint(tr("decor_entities.hint"));
            f.toggle("video.beacon_enchant", tr("beacon_enchant"), GraphicsEngine::isBeaconAndEnchanting,
                    GraphicsEngine::setBeaconAndEnchanting);
        }
    }

    private static void shaders(SettingsScreen s, Form f, boolean search) {
        if (!search) {
            f.block(s.shaders);
        } else {
            f.section(Txt.tr("phase-core.settings.page.shaders")).single();
            f.button("shaders.open", Txt.tr("phase-core.settings.page.shaders"), Txt.tr("phase-core.settings.open"),
                    Icon.SUN, () -> s.open(Page.SHADERS, 0))
                    .hint(Txt.tr("phase-core.settings.page.shaders.sub"))
                    .context("shaders шейдеры shaderpacks");
        }
    }

    private static void module(Form f, Module m) {
        if (m == null) {
            return;
        }
        f.toggle("module." + m.id(), Txt.tr(m.nameKey()), m::isEnabled, m::setEnabled).hint(Txt.tr(m.descKey()));
    }

    private static int cloudIndex(CloudRenderMode mode) {
        return mode == CloudRenderMode.OFF ? 0 : mode == CloudRenderMode.FAST ? 1 : 2;
    }

    /** Graphics mode like the vanilla button: Fabulous on a flagged GPU asks first. */
    private static void setGraphics(SettingsScreen s, GraphicsMode mode) {
        MinecraftClient mc = s.mc();
        var warnings = mc.getVideoWarningManager();
        if (mode == GraphicsMode.FABULOUS && warnings.canWarn()) {
            s.openPopoverFor(new FabulousPopover(s));
            return;
        }
        mc.options.getGraphicsMode().setValue(mode);
        GraphicsEngine.reloadWorld(mc);
    }

    static void acceptFabulous(SettingsScreen s) {
        MinecraftClient mc = s.mc();
        mc.options.getGraphicsMode().setValue(GraphicsMode.FABULOUS);
        GraphicsEngine.reloadWorld(mc);
        mc.getVideoWarningManager().acceptAfterWarnings();
    }

    /** Three one-click Phase graphics presets at the top of the Graphics page. */
    private record PresetStrip(SettingsScreen s) implements Form.Block {
        private static final float CARD_H = 54f;
        private static final float GAP = 8f;

        @Override
        public float height(Gfx g, float w) {
            return CARD_H + Form.SECTION_GAP;
        }

        @Override
        public void render(Gfx g, Ui ui, float x, float y, float w) {
            GameOptions o = s.mc().options;
            Preset active = GraphicsEngine.activePreset(o);
            Preset[] presets = Preset.values();
            Icon[] icons = {Icon.BOLT, Icon.LAYERS, Icon.SUN};
            String[] keys = {"max_fps", "balanced", "quality"};
            float cw = (w - GAP * (presets.length - 1)) / presets.length;

            for (int i = 0; i < presets.length; i++) {
                Preset p = presets[i];
                String id = "preset#" + keys[i];
                float cx = x + i * (cw + GAP);
                float hv = ui.hover(id);
                boolean sel = p == active;

                int fill = Colors.lerp(Colors.withAlpha(Colors.SURFACE_2, 0.65f), Colors.withAlpha(Colors.SURFACE_3, 0.85f), hv);
                int edge = sel ? ThemeAccent.current() : Colors.lerp(Colors.LINE, Colors.LINE_STRONG, hv);
                g.panel(cx, y, cw, CARD_H, Form.CARD_R, fill, edge);
                if (sel) {
                    g.stroke(cx, y, cw, CARD_H, Form.CARD_R, g.px() * 1.4f, ThemeAccent.current());
                }

                float iconBox = 18f;
                g.round(cx + 9f, y + 8f, iconBox, iconBox, W.CHIP_R,
                        sel ? Colors.withAlpha(ThemeAccent.current(), 0.22f) : Colors.withAlpha(Colors.BONE, 0.04f));
                Icons.draw(g, icons[i], cx + 9f + iconBox / 2f, y + 8f + iconBox / 2f, 10.5f, sel ? ThemeAccent.current() : Colors.BONE);

                String title = Txt.tr("phase-core.settings.video.preset." + keys[i]);
                float titleMax = cw - 36f - (sel ? 14f : 0f);
                Txt.draw(g, Txt.fit(g, title, Txt.BODY, titleMax, Weight.SEMIBOLD), cx + 32f,
                        y + 8f + (iconBox - Txt.height(g, Txt.BODY)) / 2f, Txt.BODY, Colors.BONE, Weight.SEMIBOLD);
                if (sel) {
                    Icons.draw(g, Icon.CHECK, cx + cw - 12f, y + 8f + iconBox / 2f, 9f, ThemeAccent.current());
                }

                String desc = Txt.tr("phase-core.settings.video.preset." + keys[i] + ".desc");
                List<String> lines = Txt.wrap(g, desc, Txt.SMALL, cw - 18f, 2);
                float ly = y + 30f;
                for (String line : lines) {
                    Txt.draw(g, line, cx + 9f, ly, Txt.SMALL, Colors.DUST);
                    ly += 10.5f;
                }

                ui.click(id, cx, y, cw, CARD_H, () -> {
                    GraphicsEngine.applyPreset(s.mc(), o, p);
                    s.showToast(Txt.tr("phase-core.settings.video.preset_applied", title));
                });
            }
        }
    }

    // ---- sound ----------------------------------------------------------------------------------

    private static void sound(Form f, GameOptions o) {
        f.section(tr("section.master")).single();
        volume(f, o, SoundCategory.MASTER);
        f.section(tr("section.categories"));
        for (SoundCategory c : SOUNDS) {
            volume(f, o, c);
        }
        f.section(tr("section.hearing"));
        f.toggle("sound.subtitles", tr("subtitles"), () -> o.getShowSubtitles().getValue(), v -> o.getShowSubtitles().setValue(v))
                .hint(tr("subtitles.hint"));
        f.toggle("sound.directional", tr("directional_audio"), () -> o.getDirectionalAudio().getValue(),
                v -> o.getDirectionalAudio().setValue(v)).hint(tr("directional_audio.hint"));
    }

    private static void volume(Form f, GameOptions o, SoundCategory c) {
        var option = o.getSoundVolumeOption(c);
        f.slider("sound." + c.getName(), tr("sound." + c.getName()), 0, 1, 0.01, option::getValue, option::setValue,
                v -> offOr(v, pct(v)), true);
    }

    // ---- controls -------------------------------------------------------------------------------

    private static void controls(SettingsScreen s, Form f, GameOptions o, boolean search) {
        movement(f, o);
        if (!search) {
            f.titledBlock(tr("section.keyboard"), new KeyboardMap(s));
        }
        String filter = search ? null : s.keyFilter();
        if (filter != null) {
            // a key picked on the map: its actions right under the map
            f.block(new FilterBar(s, filter));
        }
        KeyBinding[] keys = o.allKeys.clone();
        Arrays.sort(keys);
        Map<String, List<KeyBinding>> byCategory = new LinkedHashMap<>();
        for (KeyBinding k : keys) {
            if (filter != null && !filter.equals(k.getBoundKeyTranslationKey())) {
                continue;
            }
            byCategory.computeIfAbsent(k.getCategory(), c -> new ArrayList<>()).add(k);
        }
        for (Map.Entry<String, List<KeyBinding>> e : byCategory.entrySet()) {
            f.section(Text.translatable(e.getKey()).getString());
            for (KeyBinding k : e.getValue()) {
                String name = Text.translatable(k.getTranslationKey()).getString();
                f.bind("bind." + k.getTranslationKey(), name, k).context(KeyLabels.of(k) + " "
                        + k.getBoundKeyLocalizedText().getString() + " " + tr("section.keyboard"));
            }
        }
    }

    private static void movement(Form f, GameOptions o) {
        f.section(tr("section.movement"));
        f.slider("controls.sensitivity", tr("sensitivity"), 0, 1, 0.005, () -> o.getMouseSensitivity().getValue(),
                v -> o.getMouseSensitivity().setValue(v), v -> Math.round(v * 200) + "%", true)
                .hint(tr("sensitivity.hint")).context("mouse sensitivity мышь чувствительность");
        if (InputUtil.isRawMouseMotionSupported()) {
            f.toggle("controls.raw", tr("raw_input"), () -> o.getRawMouseInput().getValue(), v -> o.getRawMouseInput().setValue(v))
                    .hint(tr("raw_input.hint")).context("raw input прямой ввод мышь");
        }
        f.toggle("controls.invert", tr("invert_mouse"), () -> o.getInvertYMouse().getValue(), v -> o.getInvertYMouse().setValue(v))
                .hint(tr("invert_mouse.hint"));
        f.toggle("controls.auto_jump", tr("auto_jump"), () -> o.getAutoJump().getValue(), v -> o.getAutoJump().setValue(v))
                .hint(tr("auto_jump.hint"));
        String[] modes = trs("mode.hold", "mode.toggle");
        f.choice("controls.sprint", tr("sprint"), modes, () -> o.getSprintToggled().getValue() ? 1 : 0,
                i -> o.getSprintToggled().setValue(i == 1)).hint(tr("sprint.hint"));
        f.choice("controls.sneak", tr("sneak"), modes, () -> o.getSneakToggled().getValue() ? 1 : 0,
                i -> o.getSneakToggled().setValue(i == 1)).hint(tr("sneak.hint"));
    }

    /** "Actions on Q" with a way back to the full list. */
    private record FilterBar(SettingsScreen s, String key) implements Form.Block {
        @Override
        public float height(Gfx g, float w) {
            return 24f + Form.SECTION_GAP;
        }

        @Override
        public void render(Gfx g, Ui ui, float x, float y, float w) {
            String name = KeyLabels.fromTranslationKey(key);
            int n = s.conflicts().on(key).size();
            g.round(x, y, w, 24f, Form.CARD_R, Colors.withAlpha(ThemeAccent.current(), 0.10f));
            g.stroke(x, y, w, 24f, Form.CARD_R, g.px(), Colors.withAlpha(ThemeAccent.current(), 0.35f));
            String text = Txt.tr("phase-core.settings.controls.filter", name, n);
            Txt.draw(g, Txt.fit(g, text, Txt.BODY, w - 130f), x + 10f, y + (24f - Txt.height(g, Txt.BODY)) / 2f, Txt.BODY, Colors.BONE);
            String reset = Txt.tr("phase-core.settings.controls.show_all");
            float bw = W.labelWidth(g, reset, Icon.CLOSE, Txt.BODY) + 16f;
            W.ghost(ui, g, "filter#clear", x + w - bw - 3f, y + 3f, bw, 18f, reset, Icon.CLOSE, false, () -> s.setKeyFilter(null));
        }
    }

    // ---- skin -----------------------------------------------------------------------------------

    private static void skin(SettingsScreen s, Form f, GameOptions o) {
        f.aside(s.skin, 0.42f);
        f.section(tr("section.layers")).single();
        for (PlayerModelPart part : PARTS) {
            f.toggle("skin." + part.getName(), tr("part." + part.getName()), () -> o.isPlayerModelPartEnabled(part),
                    v -> o.togglePlayerModelPart(part, v));
        }
        f.section(tr("section.hand")).single();
        f.choice("skin.main_hand", tr("main_hand"), trs("hand.left", "hand.right"), () -> o.getMainArm().getValue() == Arm.LEFT ? 0 : 1,
                i -> o.getMainArm().setValue(i == 0 ? Arm.LEFT : Arm.RIGHT));
    }

    // ---- chat -----------------------------------------------------------------------------------

    private static void chat(Form f, GameOptions o) {
        f.section(tr("section.messages"));
        f.choice("chat.visibility", tr("chat_visibility"), trs("chat.shown", "chat.commands", "chat.hidden"),
                () -> o.getChatVisibility().getValue().getId(), i -> o.getChatVisibility().setValue(ChatVisibility.byId(i)));
        f.toggle("chat.colors", tr("chat_colors"), () -> o.getChatColors().getValue(), v -> o.getChatColors().setValue(v));
        f.toggle("chat.links", tr("chat_links"), () -> o.getChatLinks().getValue(), v -> o.getChatLinks().setValue(v));
        f.toggle("chat.links_prompt", tr("chat_links_prompt"), () -> o.getChatLinksPrompt().getValue(),
                v -> o.getChatLinksPrompt().setValue(v));
        f.toggle("chat.suggestions", tr("command_suggestions"), () -> o.getAutoSuggestions().getValue(),
                v -> o.getAutoSuggestions().setValue(v));
        f.toggle("chat.hide_names", tr("hide_matched_names"), () -> o.getHideMatchedNames().getValue(),
                v -> o.getHideMatchedNames().setValue(v)).hint(tr("hide_matched_names.hint"));
        f.toggle("chat.secure", tr("only_secure_chat"), () -> o.getOnlyShowSecureChat().getValue(),
                v -> o.getOnlyShowSecureChat().setValue(v));
        f.slider("chat.delay", tr("chat_delay"), 0, 6, 0.1, () -> o.getChatDelay().getValue(), v -> o.getChatDelay().setValue(v),
                v -> v <= 0.001 ? tr("chat_delay.instant") : tr("unit.seconds", String.format(Locale.ROOT, "%.1f", v)), true);

        f.section(tr("section.appearance"));
        f.slider("chat.opacity", tr("text_opacity"), 0, 1, 0.01, () -> o.getChatOpacity().getValue(), v -> o.getChatOpacity().setValue(v),
                v -> pct(v * 0.9 + 0.1), true);
        f.slider("chat.background", tr("background_opacity"), 0, 1, 0.01, () -> o.getTextBackgroundOpacity().getValue(),
                v -> o.getTextBackgroundOpacity().setValue(v), Pages::pct, true);
        f.slider("chat.scale", tr("chat_scale"), 0, 1, 0.01, () -> o.getChatScale().getValue(), v -> o.getChatScale().setValue(v),
                v -> offOr(v, pct(v)), true);
        f.slider("chat.width", tr("chat_width"), 0, 1, 0.01, () -> o.getChatWidth().getValue(), v -> o.getChatWidth().setValue(v),
                v -> tr("unit.px", ChatHud.getWidth(v)), true);
        f.slider("chat.height_focused", tr("chat_height_focused"), 0, 1, 0.01, () -> o.getChatHeightFocused().getValue(),
                v -> o.getChatHeightFocused().setValue(v), v -> tr("unit.px", ChatHud.getHeight(v)), true);
        f.slider("chat.height_unfocused", tr("chat_height_unfocused"), 0, 1, 0.01, () -> o.getChatHeightUnfocused().getValue(),
                v -> o.getChatHeightUnfocused().setValue(v), v -> tr("unit.px", ChatHud.getHeight(v)), true);
        f.slider("chat.spacing", tr("line_spacing"), 0, 1, 0.01, () -> o.getChatLineSpacing().getValue(),
                v -> o.getChatLineSpacing().setValue(v), Pages::pct, true);
        f.toggle("chat.background_only", tr("background_chat_only"), () -> o.getBackgroundForChatOnly().getValue(),
                v -> o.getBackgroundForChatOnly().setValue(v)).hint(tr("background_chat_only.hint"));
    }

    // ---- header actions -------------------------------------------------------------------------

    /** Buttons at the right of the page title; returns the left edge they take. */
    static float actions(SettingsScreen s, Gfx g, Ui ui, Page page, float right, float y) {
        float h = 20f;
        float x = right;
        switch (page) {
            case CONTROLS -> {
                String label = Txt.tr("phase-core.settings.controls.reset_all");
                float bw = W.labelWidth(g, label, Icon.REFRESH, Txt.BODY) + 24f;
                x -= bw;
                W.secondary(ui, g, "head#reset", x, y, bw, h, label, Icon.REFRESH, true, s::resetAllBindings);
                int n = s.conflicts().conflictCount();
                String text = Txt.tr("phase-core.settings.controls.conflicts", n);
                int dotColor = n > 0 ? Colors.CORAL : Colors.OK;
                int txtColor = n > 0 ? Colors.CORAL : Colors.DUST;
                float tw = Txt.width(g, text, Txt.SMALL, Weight.MEDIUM);
                x -= tw + 22f;
                W.dot(g, x + 4f, y + h / 2f, dotColor, false);
                Txt.draw(g, text, x + 11f, y + (h - Txt.height(g, Txt.SMALL)) / 2f, Txt.SMALL, txtColor, Weight.MEDIUM);
            }
            case SKIN -> {
                String label = Txt.tr("phase-core.settings.skin.wardrobe");
                float bw = W.labelWidth(g, label, Icon.HANGER, Txt.BODY) + 24f;
                x -= bw;
                W.secondary(ui, g, "head#wardrobe", x, y, bw, h, label, Icon.HANGER, true, s::openWardrobe);
            }
            case LANGUAGE -> {
                float fw = Math.min(200f, (right - x) + 200f);
                x -= fw;
                s.pageSearch(g, x, y, fw);
            }
            case PACKS -> x = s.packs.actions(g, ui, right, y, h);
            default -> {
            }
        }
        return x;
    }

    /** Confirmation for Fabulous graphics on a GPU the game has warnings for. */
    private static final class FabulousPopover implements dev.phasecore.ui.screen.PhaseScreen.Popover {
        private final SettingsScreen s;

        FabulousPopover(SettingsScreen s) {
            this.s = s;
        }

        @Override
        public float[] bounds(float screenW, float screenH) {
            float w = 300f;
            float h = 112f;
            return new float[]{(screenW - w) / 2f, (screenH - h) / 2f, w, h};
        }

        @Override
        public void render(Gfx g, Ui ui, float x, float y, float w, float h) {
            g.shadow(x, y, w, h, W.MODAL_R, 0f, 6f, 6f, 18f, Colors.SHADOW);
            g.round(x, y, w, h, W.MODAL_R, Colors.withAlpha(Colors.SURFACE_1, 0.96f));
            g.stroke(x, y, w, h, W.MODAL_R, g.px(), Colors.LINE_STRONG);
            Txt.drawBold(g, Txt.tr("phase-core.settings.fabulous.title"), x + 16f, y + 16f, Txt.BODY, Colors.BONE);
            List<String> lines = Txt.wrap(g, Txt.tr("phase-core.settings.fabulous.body"), Txt.SMALL, w - 32f, 3);
            float ly = y + 32f;
            for (String line : lines) {
                Txt.draw(g, line, x + 16f, ly, Txt.SMALL, Colors.DUST);
                ly += 11f;
            }
            float bw = 104f;
            W.primary(ui, g, "fab#yes", x + w - 16f - bw, y + h - 16f - W.BUTTON_H, bw, W.BUTTON_H,
                    Txt.tr("phase-core.settings.fabulous.enable"), null, true, () -> {
                        acceptFabulous(s);
                        s.dismissPopover();
                    });
            W.secondary(ui, g, "fab#no", x + w - 16f - bw * 2f - 8f, y + h - 16f - W.BUTTON_H, bw, W.BUTTON_H,
                    Txt.tr("phase-core.settings.fabulous.cancel"), null, true, () -> {
                        s.mc().getVideoWarningManager().cancelAfterWarnings();
                        s.dismissPopover();
                    });
        }
    }
}
