package dev.phasecore.module.impl;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.phasecore.mixin.OverlayTextureAccessor;
import dev.phasecore.module.Module;
import dev.phasecore.module.ModuleCategory;
import dev.phasecore.module.ModuleIds;
import dev.phasecore.module.setting.ColorSetting;
import dev.phasecore.module.setting.FloatSetting;
import dev.phasecore.module.setting.Setting;
import dev.phasecore.ui.core.Colors;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import org.lwjgl.opengl.GL13;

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
    public void tick(MinecraftClient client) {
        if (!dirty || client.gameRenderer == null) {
            return;
        }
        dirty = false;
        OverlayTexture overlay = client.gameRenderer.getOverlayTexture();
        NativeImageBackedTexture texture = ((OverlayTextureAccessor) overlay).phasecore$texture();
        NativeImage image = texture.getImage();
        if (image == null) {
            return;
        }
        int texel = isActive() ? Colors.overlayAbgr(color.argb(), strength.value()) : VANILLA_ABGR;
        for (int y = 0; y < 8; y++) {
            for (int x = 0; x < 16; x++) {
                image.setColor(x, y, texel);
            }
        }
        RenderSystem.activeTexture(GL13.GL_TEXTURE1);
        texture.bindTexture();
        image.upload(0, 0, 0, 0, 0, image.getWidth(), image.getHeight(), false, true, false, false);
        RenderSystem.activeTexture(GL13.GL_TEXTURE0);
    }
}
