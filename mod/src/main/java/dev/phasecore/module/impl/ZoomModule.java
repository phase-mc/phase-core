package dev.phasecore.module.impl;

import dev.phasecore.module.ActionKeyModule;
import dev.phasecore.module.ModuleCategory;
import dev.phasecore.module.ModuleIds;
import dev.phasecore.module.setting.BoolSetting;
import dev.phasecore.module.setting.FloatSetting;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;

/** Hold the zoom key (C by default); the wheel changes the zoom while held. */
public final class ZoomModule extends ActionKeyModule {
    private final FloatSetting factor = add(new FloatSetting("zoom_factor", 4f, 2f, 10f, 0.5f, FloatSetting.Format.MULTIPLIER));
    private final BoolSetting smooth = add(new BoolSetting("smooth", true));
    private final BoolSetting scroll = add(new BoolSetting("scroll", true));
    private final BoolSetting slowMouse = add(new BoolSetting("slow_mouse", true));

    private boolean held;
    private float target = 1f;
    private float current = 1f;
    private long lastNanos;

    public ZoomModule(KeyBinding key) {
        super(ModuleIds.ZOOM, ModuleCategory.UTILITIES, true, key);
    }

    public boolean active() {
        return isActive() && held;
    }

    public void tick(MinecraftClient client) {
        boolean now = isActive() && client.currentScreen == null && client.player != null && key().isPressed();
        if (now && !held) {
            target = factor.value();
        }
        held = now;
    }

    /** Wheel while zooming; returns true when the scroll was used. */
    public boolean onScroll(double amount) {
        if (!active() || !scroll.on() || amount == 0) {
            return false;
        }
        target = (float) Math.max(1.5, Math.min(32.0, target * Math.pow(1.15, Math.signum(amount))));
        return true;
    }

    /** Current FOV divisor, eased on real frame time. */
    public float fovDivisor() {
        long t = System.nanoTime();
        float dt = lastNanos == 0 ? 0f : Math.min(0.1f, (t - lastNanos) / 1_000_000_000f);
        lastNanos = t;
        float goal = active() ? target : 1f;
        if (!smooth.on()) {
            current = goal;
        } else {
            float k = 1f - (float) Math.exp(-dt * 14f);
            current += (goal - current) * k;
            if (Math.abs(goal - current) < 0.002f) {
                current = goal;
            }
        }
        return current;
    }

    /** Mouse sensitivity multiplier while zoomed, so aiming stays steady. */
    public double mouseScale() {
        return slowMouse.on() && current > 1.01f ? 1.0 / current : 1.0;
    }
}
