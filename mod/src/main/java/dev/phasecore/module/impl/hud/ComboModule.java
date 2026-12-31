package dev.phasecore.module.impl.hud;

import dev.phasecore.combat.CombatEvents;
import dev.phasecore.config.HudPosition;
import dev.phasecore.hud.HudModule;
import dev.phasecore.hud.ValueElement;
import dev.phasecore.module.ModuleCategory;
import dev.phasecore.module.ModuleIds;
import dev.phasecore.ui.core.Motion;
import net.minecraft.client.Minecraft;

/** Hits in a row the server confirmed, until the player takes one or pauses. From the second one on. */
public final class ComboModule extends HudModule {
    /** Over the reach. */
    static final HudPosition PLACE = new HudPosition(1f, 1f, -62, -107);

    public ComboModule() {
        super(ModuleIds.COMBO, ModuleCategory.COMBAT, false);
        addPlate();
        hud(new Element());
    }

    private final class Element extends ValueElement {
        Element() {
            super(ModuleIds.COMBO, ComboModule.this, ComboModule.this.style, PLACE, "phase-core.hud.combo_word");
        }

        @Override
        protected String value(Minecraft client, boolean preview) {
            int hits = CombatEvents.STREAK.hits(Motion.millis());
            return hits > 1 ? "×" + hits : preview ? "×3" : "";
        }
    }
}
