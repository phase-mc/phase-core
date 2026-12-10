package dev.phasecore.module.impl;

import dev.phasecore.module.Module;
import dev.phasecore.module.ModuleCategory;
import dev.phasecore.module.ModuleIds;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;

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
    public void tick(MinecraftClient client) {
        KeyBinding sprint = client.options.sprintKey;
        // the vanilla "Sprint: Toggle" option already latches the key; forcing it would flip it every tick
        if (!isActive() || client.player == null || client.options.getSprintToggled().getValue()) {
            release(client);
            return;
        }
        while (sprint.wasPressed()) {
            locked = !locked;
        }
        if (locked && client.currentScreen == null) {
            sprint.setPressed(true);
            forcing = true;
        } else {
            release(client);
        }
    }

    private void release(MinecraftClient client) {
        if (forcing) {
            forcing = false;
            KeyBinding.updatePressedStates();
        }
    }

    @Override
    protected void onDisable() {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client != null && client.options != null) {
            release(client);
        }
    }
}
