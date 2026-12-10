package dev.phasecore.ui.settings;

import dev.phasecore.PhaseCoreClient;
import dev.phasecore.PhaseKeys;
import dev.phasecore.config.PhaseConfig;
import dev.phasecore.sync.LanguageSync;
import dev.phasecore.sync.LauncherSync;
import dev.phasecore.ui.KeyLabels;
import dev.phasecore.ui.Ui;
import dev.phasecore.ui.W;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.core.ThemeAccent;
import dev.phasecore.ui.core.Motion;
import dev.phasecore.ui.render.FontTiers.Weight;
import dev.phasecore.ui.render.Gfx;
import dev.phasecore.ui.render.Icons;
import dev.phasecore.ui.render.Icons.Icon;
import dev.phasecore.ui.render.Txt;
import dev.phasecore.ui.sky.SkyRenderer;
import dev.phasecore.ui.sky.SkyTheme;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

/** The Phase Core pages: general, lobby, pause, screens and the way into modules. */
final class PhasePages {
    private PhasePages() {
    }

    private static String tr(String key, Object... args) {
        return Txt.tr("phase-core.settings." + key, args);
    }

    private static PhaseConfig config() {
        return PhaseCoreClient.get().config().data();
    }

    /** A Phase preference toggle saved to config.json. */
    private static Form.Row pref(Form f, String key, String label, Function<PhaseConfig, Boolean> get,
                                 java.util.function.BiConsumer<PhaseConfig, Boolean> set) {
        return f.toggle("phase." + key, label, () -> get.apply(config()), v -> {
            set.accept(config(), v);
            PhaseCoreClient.get().config().markDirty();
        });
    }

    static void build(SettingsScreen s, Form f, Page page, boolean search) {
        switch (page) {
            case GENERAL -> general(s, f);
            case LOBBY -> lobby(s, f, search);
            case PAUSE -> pause(f);
            case SCREENS -> screens(f);
            case MODULES -> modules(s, f, search);
            default -> {
            }
        }
    }

    private static final float[] UI_SCALES = {0f, 0.875f, 1.0f, 1.25f};

    private static int uiScaleIndex(float value) {
        if (value <= 0f) {
            return 0;
        }
        int best = 2;
        float bestDist = Float.MAX_VALUE;
        for (int i = 1; i < UI_SCALES.length; i++) {
            float d = Math.abs(UI_SCALES[i] - value);
            if (d < bestDist) {
                bestDist = d;
                best = i;
            }
        }
        return best;
    }

    private static void general(SettingsScreen s, Form f) {
        f.section(tr("section.interface")).single();
        f.choice("phase.language", tr("language"), new String[]{"Русский", "English"},
                () -> LauncherSync.RU.equals(LanguageSync.currentSyncLanguage(s.mc())) ? 0 : 1,
                i -> LanguageSync.choose(s.mc(), i == 0 ? LauncherSync.RU : LauncherSync.EN)).hint(tr("language.hint"))
                .context("ru en language язык");
        f.choice("phase.ui_scale", tr("ui_scale"),
                new String[]{tr("ui_scale.auto"), "85%", "100%", "125%"},
                () -> uiScaleIndex(config().uiScale),
                i -> {
                    config().uiScale = UI_SCALES[i];
                    PhaseCoreClient.get().config().markDirty();
                }).hint(tr("ui_scale.hint")).context("scale gui hud масштаб размер меню интерфейс");
        pref(f, "reduced_motion", tr("reduced_motion"), c -> c.reducedMotion, (c, v) -> {
            c.reducedMotion = v;
            Motion.setReduced(v);
        }).hint(tr("reduced_motion.hint"));
        f.section(tr("section.keys")).single();
        f.bind("phase.clickgui_key", tr("clickgui_key"), PhaseKeys.modules).hint(tr("clickgui_key.hint")).context("clickgui right shift");
    }

    private static void lobby(SettingsScreen s, Form f, boolean search) {
        if (!search) {
            f.titledBlock(tr("section.sky"), new Themes());
        }
        f.section(tr("section.lobby_blocks"));
        pref(f, "lobby.quick_play", tr("lobby.quick_play"), c -> c.lobby.quickPlay, (c, v) -> c.lobby.quickPlay = v)
                .hint(tr("lobby.quick_play.hint"));
        pref(f, "lobby.lan", tr("lobby.lan"), c -> c.lobby.lanStatus, (c, v) -> c.lobby.lanStatus = v).hint(tr("lobby.lan.hint"));
    }

    private static void pause(Form f) {
        f.section(tr("section.pause"));
        pref(f, "pause.blur", tr("pause.blur"), c -> c.pause.blur, (c, v) -> c.pause.blur = v).hint(tr("pause.blur.hint"));
        pref(f, "pause.lan", tr("pause.lan"), c -> c.pause.lanButton, (c, v) -> c.pause.lanButton = v).hint(tr("pause.lan.hint"));
    }

    private static void screens(Form f) {
        f.section(tr("section.screens")).single();
        pref(f, "screens.settings", tr("screens.settings"), c -> c.screens.settings, (c, v) -> c.screens.settings = v)
                .hint(tr("screens.settings.hint"));
        pref(f, "screens.pause", tr("screens.pause"), c -> c.screens.pause, (c, v) -> c.screens.pause = v)
                .hint(tr("screens.pause.hint"));
    }

    private static void modules(SettingsScreen s, Form f, boolean search) {
        if (!search) {
            f.block(new ModuleCards(s));
        }
        f.section(tr("section.modules_keys")).single();
        if (search) {
            // the cards are not searchable; these rows are what search finds on this page
            f.button("phase.open_modules", tr("modules.clickgui"), tr("modules.clickgui_open"), Icon.HUD, s::openModules);
            f.button("phase.open_hud", tr("modules.hud"), tr("modules.hud_open"), Icon.MOVE, s::openHudEditor)
                    .hint(tr("modules.hud.hint"));
        } else {
            // the same binding as on the General page; search shows it once, from there
            f.bind("phase.modules_key", tr("clickgui_key"), PhaseKeys.modules).hint(tr("clickgui_key.hint"));
        }
    }

    // ---- blocks ---------------------------------------------------------------------------------

    /** Sky themes as small preview cards; the active one has the accent edge. */
    private static final class Themes implements Form.Block {
        private static float cardW(float w) {
            int n = SkyTheme.values().length;
            return (w - (n - 1) * 10f) / n;
        }

        @Override
        public float height(Gfx g, float w) {
            return cardW(w) * 0.52f + 26f + Form.SECTION_GAP;
        }

        @Override
        public void render(Gfx g, Ui ui, float x, float y, float w) {
            SkyTheme current = SkyTheme.byId(config().theme);
            float cw = cardW(w);
            float ch = cw * 0.52f;
            int i = 0;
            for (SkyTheme t : SkyTheme.values()) {
                float cx = x + i * (cw + 10f);
                String id = "theme#" + t.id;
                float hv = ui.hover(id);
                boolean active = t == current;
                g.round(cx, y, cw, ch + 26f, Form.CARD_R, Colors.withAlpha(Colors.lerp(Colors.SURFACE_2, Colors.SURFACE_3, hv), 0.85f));
                if (t.usesPanorama()) {
                    // the game's own panorama: a daylit world, shown as graphite sky over warm ground
                    g.roundGradient(cx + 4f, y + 4f, cw - 8f, ch - 4f, Form.CARD_R - 2f, 0xFF2C2C31, 0xFF4A3F2E);
                    Icons.draw(g, Icon.WORLD, cx + cw / 2f, y + ch / 2f + 2f, 16f, Colors.withAlpha(Colors.BONE, 0.8f));
                } else {
                    // the sky's own moon at the lobby's phase: the eclipse stays a dark disc with its ring
                    g.roundGradient(cx + 4f, y + 4f, cw - 8f, ch - 4f, Form.CARD_R - 2f, t.top, t.horizon);
                    SkyRenderer.moon(g, t, cx + cw * 0.7f, y + ch * 0.38f, Math.max(3f, cw * 0.06f), SkyRenderer.fullness(-1),
                            false, false);
                }
                g.stroke(cx, y, cw, ch + 26f, Form.CARD_R, active ? g.px() * 1.5f : g.px(),
                        active ? ThemeAccent.current() : Colors.lerp(Colors.LINE, Colors.LINE_STRONG, hv));
                Txt.draw(g, Txt.fit(g, Txt.tr(t.nameKey()), Txt.BODY, cw - 30f, Weight.MEDIUM), cx + 10f, y + ch + 9f, Txt.BODY,
                        active ? Colors.BONE : Colors.DUST, Weight.MEDIUM);
                if (active) {
                    Icons.draw(g, Icon.CHECK, cx + cw - 14f, y + ch + 12f, 9f, ThemeAccent.current());
                }
                ui.click(id, cx, y, cw, ch + 26f, () -> {
                    config().theme = t.id;
                    PhaseCoreClient.get().config().markDirty();
                });
                i++;
            }
        }
    }

    /** ClickGUI and HUD editor as two cards with one main action. */
    private record ModuleCards(SettingsScreen s) implements Form.Block {
        @Override
        public float height(Gfx g, float w) {
            return 108f + Form.SECTION_GAP;
        }

        @Override
        public void render(Gfx g, Ui ui, float x, float y, float w) {
            float gap = 12f;
            float cw = (w - gap) / 2f;
            int enabled = 0;
            List<dev.phasecore.module.Module> all = PhaseCoreClient.get().modules().all();
            for (var m : all) {
                if (m.isEnabled()) {
                    enabled++;
                }
            }
            card(g, ui, x, y, cw, Icon.HUD, tr("modules.clickgui"), tr("modules.clickgui.body", enabled, all.size()),
                    KeyLabels.of(PhaseKeys.modules), true, tr("modules.clickgui_open"), b -> s.openModules());
            card(g, ui, x + cw + gap, y, cw, Icon.MOVE, tr("modules.hud"), tr("modules.hud.hint"), null, false,
                    tr("modules.hud_open"), b -> s.openHudEditor());
        }

        private static void card(Gfx g, Ui ui, float x, float y, float w, Icon icon, String title, String body, String key,
                                 boolean primary, String action, Consumer<Boolean> run) {
            float h = 108f;
            g.panel(x, y, w, h, Form.CARD_R, Colors.withAlpha(Colors.SURFACE_2, 0.85f), Colors.LINE);
            g.round(x + 14f, y + 14f, 26f, 26f, 5f, Colors.withAlpha(ThemeAccent.current(), 0.14f));
            Icons.draw(g, icon, x + 27f, y + 27f, 14f, Colors.BONE);
            Txt.drawBold(g, Txt.fit(g, title, Txt.BODY, w - 110f), x + 50f, y + 17f, Txt.BODY, Colors.BONE);
            if (key != null) {
                float kw = Txt.monoWidth(g, key, Txt.SMALL) + 8f;
                W.keycap(g, x + w - 14f - kw, y + 15f, key);
            }
            List<String> lines = Txt.wrap(g, body, Txt.SMALL, w - 64f, 2);
            float ly = y + 31f;
            for (String l : lines) {
                Txt.draw(g, l, x + 50f, ly, Txt.SMALL, Colors.DUST);
                ly += 11f;
            }
            float bw = W.labelWidth(g, action, null, Txt.BODY) + 32f;
            String id = "mod#" + title;
            if (primary) {
                W.primary(ui, g, id, x + 50f, y + h - 14f - W.BUTTON_H, bw, W.BUTTON_H, action, null, true, () -> run.accept(true));
            } else {
                W.secondary(ui, g, id, x + 50f, y + h - 14f - W.BUTTON_H, bw, W.BUTTON_H, action, null, true, () -> run.accept(true));
            }
        }
    }
}
