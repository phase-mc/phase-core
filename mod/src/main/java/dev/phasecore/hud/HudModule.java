package dev.phasecore.hud;

import dev.phasecore.module.Module;
import dev.phasecore.module.ModuleCategory;

/** A module that is one HUD element, with plate, opacity and accent settings. */
public abstract class HudModule extends Module {
    protected final HudStyle style = new HudStyle();

    protected HudModule(String id, boolean enabledByDefault) {
        this(id, ModuleCategory.INTERFACE, enabledByDefault);
    }

    protected HudModule(String id, ModuleCategory category, boolean enabledByDefault) {
        super(id, category, enabledByDefault);
    }

    /** Adds the shared style settings; call at the end of the subclass constructor. */
    protected void addStyle() {
        addPlate();
        add(style.accent);
    }

    /** The plate alone, for widgets with nothing to paint in an accent. */
    protected void addPlate() {
        add(style.background);
        add(style.opacity);
    }
}
