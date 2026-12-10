package dev.phasecore.module.impl.hud;

import dev.phasecore.Features;
import dev.phasecore.config.HudPosition;
import dev.phasecore.hud.HudElement;
import dev.phasecore.hud.HudModule;
import dev.phasecore.module.ModuleIds;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.render.Gfx;
import dev.phasecore.ui.render.Txt;
import net.minecraft.client.MinecraftClient;

/**
 * Sprint status on the HUD: shown while the player sprints, and while Toggle Sprint holds its lock. The dot is
 * in the accent when the lock is on. Used to be a switch of Toggle Sprint; config schema 7 moved it here.
 */
public final class SprintStatusModule extends HudModule {
    /** Under the ping, over the coordinates (schema 8; it stood under the CPS before). */
    static final HudPosition PLACE = new HudPosition(0f, 0f, 4, 40);
    public SprintStatusModule() {
        super(ModuleIds.SPRINT_STATUS, false);
        addStyle();
        hud(new Status());
    }

    private static boolean lockOn() {
        return Features.sprint != null && Features.sprint.locked();
    }

    private final class Status extends HudElement {
        private String text = "";
        private boolean wasLocked;
        private int epoch = -1;
        private float textW;
        private boolean measured;

        Status() {
            super(ModuleIds.SPRINT_STATUS, SprintStatusModule.this, SprintStatusModule.this.style, PLACE);
        }

        @Override
        protected boolean hasContent(MinecraftClient client) {
            return client.player != null && (lockOn() || client.player.isSprinting());
        }

        @Override
        public void update(MinecraftClient client, boolean preview) {
            boolean lock = lockOn() || preview;
            if (!measured || lock != wasLocked || epoch != Txt.epoch()) {
                measured = true;
                wasLocked = lock;
                epoch = Txt.epoch();
                text = Txt.tr(lock ? "phase-core.hud.sprint_toggled" : "phase-core.hud.sprint_held");
                textW = Txt.measure(text, 1f);
            }
        }

        @Override
        public float width() {
            return 10 + 7 + textW;
        }

        @Override
        public float height() {
            return 16;
        }

        @Override
        public void render(Gfx g, MinecraftClient client, boolean preview) {
            style.plate(g, width(), height());
            g.circle(8, 8, 2f, wasLocked ? style.accent() : Colors.ASH);
            Txt.draw(g, text, 12, 4.5f, 1f, Colors.BONE, style.textShadow());
        }
    }
}
