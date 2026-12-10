package dev.phasecore.module.impl.hud;

import dev.phasecore.config.HudPosition;
import dev.phasecore.hud.HudElement;
import dev.phasecore.hud.HudManager;
import dev.phasecore.hud.HudModule;
import dev.phasecore.module.ModuleCategory;
import dev.phasecore.module.ModuleIds;
import dev.phasecore.module.setting.BoolSetting;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.render.FontTiers.Weight;
import dev.phasecore.ui.render.Gfx;
import dev.phasecore.ui.render.Txt;
import net.minecraft.client.MinecraftClient;

/** Clicks per second for the left and (optionally) right mouse button. */
public final class CpsModule extends HudModule {
    /** Over the keystrokes at the bottom right, right edges together, so the left column fits a 720p screen. */
    static final HudPosition PLACE = new HudPosition(1f, 1f, -62, -71);
    private final BoolSetting showRight = add(new BoolSetting("show_right", true));
    private final HudManager hud;

    public CpsModule(HudManager hud) {
        super(ModuleIds.CPS, ModuleCategory.INTERFACE, false);
        this.hud = hud;
        addPlate();
        hud(new Element());
    }

    private final class Element extends HudElement {
        private int left = -1;
        private int right = -1;
        private boolean both;
        private String value = "";
        private float valueW;
        private float labelW;

        Element() {
            super(ModuleIds.CPS, CpsModule.this, CpsModule.this.style, PLACE);
        }

        @Override
        public void update(MinecraftClient client, boolean preview) {
            long now = System.currentTimeMillis();
            int l = hud.leftClicks().cps(now);
            int r = hud.rightClicks().cps(now);
            if (l != left || r != right || both != showRight.on() || value.isEmpty()) {
                left = l;
                right = r;
                both = showRight.on();
                value = both ? l + " | " + r : Integer.toString(l);
                valueW = Txt.measureMono(value, 1f, Weight.SEMIBOLD);
                labelW = Txt.measure("CPS", 1f);
            }
        }

        @Override
        public float width() {
            return 10 + valueW + 3 + labelW;
        }

        @Override
        public float height() {
            return 16;
        }

        @Override
        public void render(Gfx g, MinecraftClient client, boolean preview) {
            style.plate(g, width(), height());
            boolean sh = style.textShadow();
            Txt.mono(g, value, 5, 4.5f, 1f, Colors.BONE, Weight.SEMIBOLD, sh);
            Txt.draw(g, "CPS", 5 + valueW + 3, 4.5f, 1f, Colors.DUST, sh);
        }
    }
}
