package dev.phasecore.module;

import net.minecraft.client.KeyMapping;

/**
 * A module that is used through its own key (zoom, freelook). The key is a regular Minecraft key
 * binding, so it is also listed in Controls; the module switch turns the feature on or off.
 */
public abstract class ActionKeyModule extends Module {
    private final KeyMapping key;

    protected ActionKeyModule(String id, ModuleCategory category, boolean enabledByDefault, KeyMapping key) {
        super(id, category, enabledByDefault, false);
        this.key = key;
    }

    public KeyMapping key() {
        return key;
    }
}
