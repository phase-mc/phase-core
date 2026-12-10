package dev.phasecore.module.impl;

import dev.phasecore.hud.Notices;
import dev.phasecore.module.ActionKeyModule;
import dev.phasecore.module.ModuleCategory;
import dev.phasecore.module.ModuleIds;
import dev.phasecore.module.setting.ChoiceSetting;
import dev.phasecore.ui.render.Txt;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.option.Perspective;
import net.minecraft.util.math.MathHelper;

/**
 * Look around 360° without turning the player: while the key is held (or toggled) the camera
 * orbits in third person and mouse input goes to the camera only.
 */
public final class FreelookModule extends ActionKeyModule {
    private final ChoiceSetting mode = add(new ChoiceSetting("freelook_mode", "hold", "hold", "toggle"));
    private boolean active;
    private boolean wasDown;
    private boolean refused;
    private float yaw;
    private float pitch;
    private Perspective saved;

    public FreelookModule(KeyBinding key) {
        super(ModuleIds.FREELOOK, ModuleCategory.UTILITIES, false, key);
    }

    public boolean active() {
        return active;
    }

    public float yaw() {
        return yaw;
    }

    public float pitch() {
        return pitch;
    }

    public void tick(MinecraftClient client) {
        boolean refuse = isEnabled() && blocked() != null && client.currentScreen == null && key().isPressed();
        if (refuse && !refused) {
            Notices.show(Notices.Kind.BLOCKED, Txt.tr(nameKey()) + " · " + Txt.tr(blocked().translationKey()), 2400);
        }
        refused = refuse;
        boolean down = isActive() && client.player != null && key().isPressed();
        boolean want;
        if (mode.is("toggle")) {
            want = active;
            if (down && !wasDown) {
                want = !active;
            }
        } else {
            want = down && client.currentScreen == null;
        }
        if (!isActive() || client.player == null) {
            want = false;
        }
        wasDown = down;
        if (want && !active) {
            start(client);
        } else if (!want && active) {
            stop(client);
        }
    }

    private void start(MinecraftClient client) {
        active = true;
        yaw = client.player.getYaw();
        pitch = client.player.getPitch();
        saved = client.options.getPerspective();
        if (saved.isFirstPerson()) {
            client.options.setPerspective(Perspective.THIRD_PERSON_BACK);
        }
    }

    private void stop(MinecraftClient client) {
        active = false;
        if (saved != null) {
            client.options.setPerspective(saved);
            saved = null;
        }
    }

    /** Mouse movement while active; same scale as vanilla look input. */
    public void look(double dx, double dy) {
        yaw += (float) dx * 0.15f;
        pitch = MathHelper.clamp(pitch + (float) dy * 0.15f, -90f, 90f);
    }

    @Override
    protected void onDisable() {
        if (active) {
            stop(MinecraftClient.getInstance());
        }
    }
}
