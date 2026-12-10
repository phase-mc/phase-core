package dev.phasecore.module.impl.hud;

import dev.phasecore.config.HudPosition;
import dev.phasecore.hud.HudElement;
import dev.phasecore.hud.HudManager;
import dev.phasecore.hud.HudModule;
import dev.phasecore.module.ModuleIds;
import dev.phasecore.module.setting.BoolSetting;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.render.FontTiers.Weight;
import dev.phasecore.ui.render.Gfx;
import dev.phasecore.ui.render.Txt;
import net.minecraft.client.MinecraftClient;

import java.util.Locale;

/** Frames per second, with optional 1% low and average frame time. */
public final class FpsModule extends HudModule {
    /** First in the column at the top left. */
    static final HudPosition PLACE = new HudPosition(0f, 0f, 4, 4);
    private final BoolSetting showLow = add(new BoolSetting("show_low", false));
    private final BoolSetting showFrameTime = add(new BoolSetting("show_frame_time", false));
    private final HudManager hud;

    public FpsModule(HudManager hud) {
        super(ModuleIds.FPS, true);
        this.hud = hud;
        addPlate();
        hud(new Element());
    }

    private final class Element extends HudElement {
        private int fps = -1;
        private String value = "";
        private String label = "";
        private int low = -1;
        private int frameTenths = -1;
        private String extra = "";
        private boolean extraShown;
        private float valueW;
        private float labelW;
        private float extraW;

        Element() {
            super(ModuleIds.FPS, FpsModule.this, FpsModule.this.style, PLACE);
        }

        @Override
        public void update(MinecraftClient client, boolean preview) {
            int now = preview && client.player == null ? 144 : client.getCurrentFps();
            if (now != fps || label.isEmpty()) {
                fps = now;
                value = Integer.toString(now);
                label = "FPS";
                valueW = Txt.measureMono(value, 1f, Weight.SEMIBOLD);
                labelW = Txt.measure(label, 1f);
            }
            boolean wantExtra = showLow.on() || showFrameTime.on();
            if (wantExtra) {
                hud.frames().update(System.nanoTime());
                int l = Math.round(hud.frames().onePercentLow());
                int ft = Math.round(hud.frames().averageFrameMs() * 10f);
                if (l != low || ft != frameTenths || !extraShown) {
                    low = l;
                    frameTenths = ft;
                    StringBuilder sb = new StringBuilder();
                    if (showLow.on()) {
                        sb.append(Txt.tr("phase-core.hud.low", l));
                    }
                    if (showFrameTime.on()) {
                        if (!sb.isEmpty()) {
                            sb.append("  ");
                        }
                        sb.append(Txt.tr("phase-core.hud.frame_ms", String.format(Locale.ROOT, "%.1f", ft / 10f)));
                    }
                    extra = sb.toString();
                    extraW = Txt.measureMono(extra, 0.75f, Weight.MEDIUM);
                }
            }
            extraShown = wantExtra;
        }

        @Override
        public float width() {
            float line = valueW + 3 + labelW;
            return 10 + Math.max(line, extraShown ? extraW : 0);
        }

        @Override
        public float height() {
            return extraShown ? 25 : 16;
        }

        @Override
        public void render(Gfx g, MinecraftClient client, boolean preview) {
            style.plate(g, width(), height());
            boolean sh = style.textShadow();
            Txt.mono(g, value, 5, 4.5f, 1f, Colors.BONE, Weight.SEMIBOLD, sh);
            Txt.draw(g, label, 5 + valueW + 3, 4.5f, 1f, Colors.DUST, sh);
            if (extraShown) {
                Txt.mono(g, extra, 5, 15, 0.75f, Colors.DUST, Weight.MEDIUM, sh);
            }
        }
    }
}
