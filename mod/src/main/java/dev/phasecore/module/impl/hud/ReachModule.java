package dev.phasecore.module.impl.hud;

import dev.phasecore.combat.CombatEvents;
import dev.phasecore.config.HudPosition;
import dev.phasecore.hud.HudModule;
import dev.phasecore.hud.ValueElement;
import dev.phasecore.module.ModuleCategory;
import dev.phasecore.module.ModuleIds;
import dev.phasecore.ui.core.Motion;
import net.minecraft.client.Minecraft;

import java.util.Locale;

/** From the eyes to the point of the last own hit. It only measures; the reach itself is the game's. */
public final class ReachModule extends HudModule {
    /** Over the CPS. */
    static final HudPosition PLACE = new HudPosition(1f, 1f, -62, -89);

    public ReachModule() {
        super(ModuleIds.REACH, ModuleCategory.COMBAT, false);
        addPlate();
        hud(new Element());
    }

    private final class Element extends ValueElement {
        private double shown = -1;
        private String text = "";

        Element() {
            super(ModuleIds.REACH, ReachModule.this, ReachModule.this.style, PLACE, "phase-core.hud.blocks_word");
        }

        @Override
        protected String value(Minecraft client, boolean preview) {
            double reach = CombatEvents.STREAK.reach(Motion.millis());
            if (reach < 0) {
                return preview ? "2.87" : "";
            }
            if (reach != shown) {
                shown = reach;
                text = String.format(Locale.ROOT, "%.2f", reach);
            }
            return text;
        }
    }
}
