package dev.phasecore.module.impl;

import dev.phasecore.module.Module;
import dev.phasecore.module.ModuleCategory;
import dev.phasecore.module.ModuleIds;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;

/**
 * Sprint without holding the key: while the module is on, the sprint key flips a lock and the
 * game sees the key as held. Vanilla still decides whether sprinting is possible (hunger, sneaking).
 * The status on the HUD is a module of its own ({@code SprintStatusModule}).
 */
public final class ToggleSprintModule extends Module {
    private boolean locked = true;
    private boolean forcing;

    public ToggleSprintModule() {
        super(ModuleIds.TOGGLE_SPRINT, ModuleCategory.UTILITIES, false);
    }

    /** True while the sprint key holds the lock (and the module works). */
    public boolean locked() {
        return isActive() && locked;
    }

    /** Runs at the start of each client tick, before the player moves. */
    public void tick(Minecraft client) {
        KeyMapping sprint = client.options.keySprint;
        // the vanilla "Sprint: Toggle" option already latches the key; forcing it would flip it every tick
        if (!isActive() || client.player == null || client.options.toggleSprint().get()) {
            release(client);
            return;
        }
        while (sprint.consumeClick()) {
            locked = !locked;
        }
        if (locked && client.screen == null) {
            sprint.setDown(true);
            forcing = true;
        } else {
            release(client);
        }
    }

    private void release(Minecraft client) {
        if (forcing) {
            forcing = false;
            KeyMapping.setAll();
        }
    }

    @Override
    protected void onDisable() {
        Minecraft client = Minecraft.getInstance();
        if (client != null && client.options != null) {
            release(client);
        }
    }
}
