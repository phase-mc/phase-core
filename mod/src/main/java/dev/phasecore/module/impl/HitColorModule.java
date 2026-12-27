package dev.phasecore.module.impl;

import dev.phasecore.compat.HitOverlay;
import dev.phasecore.module.Module;
import dev.phasecore.module.ModuleCategory;
import dev.phasecore.module.ModuleIds;
import dev.phasecore.module.setting.ColorSetting;
import dev.phasecore.module.setting.FloatSetting;
import dev.phasecore.module.setting.Setting;
import dev.phasecore.ui.core.Colors;
import net.minecraft.client.Minecraft;

/**
 * Colour of the damage flash on entities. Vanilla tints with red from the overlay texture; this
 * rewrites the "hurt" rows of that 16×16 texture on the render thread.
 */
public final class HitColorModule extends Module {
    /** Vanilla hurt tint: red, 70% of the original colour kept (ABGR 0xB20000FF). */
    private static final int VANILLA_ABGR = 0xB20000FF;
    private static final int[] SWATCHES = {Colors.DANGER, Colors.CORAL, Colors.SUN, Colors.OK, Colors.MINT, Colors.ICE,
            Colors.MOONLIGHT, Colors.BONE};

    /** By default the accent of the theme, like every effect that carries the client's colour. */
    private final ColorSetting color = add(ColorSetting.themed("hit_color", ColorSetting.THEME, SWATCHES));
    private final FloatSetting strength = add(new FloatSetting("hit_strength", 0.4f, 0.1f, 0.8f, 0.05f, FloatSetting.Format.PERCENT));
    private boolean dirty = true;

    public HitColorModule() {
        super(ModuleIds.HIT_COLOR, ModuleCategory.COMBAT, false);
    }

    @Override
    protected void onEnable() {
        dirty = true;
    }

    @Override
    protected void onDisable() {
        dirty = true;
    }

    @Override
    protected void onSettingChanged(Setting<?> setting) {
        dirty = true;
    }

    /** Applies pending changes; must run on the render thread with a game renderer present. */
    public void tick(Minecraft client) {
        if (!dirty || client.gameRenderer == null) {
            return;
        }
        dirty = false;
        HitOverlay.paint(client, isActive() ? Colors.overlayAbgr(color.argb(), strength.value()) : VANILLA_ABGR);
    }
}
