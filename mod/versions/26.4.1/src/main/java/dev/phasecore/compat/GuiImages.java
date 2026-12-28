package dev.phasecore.compat;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.Hud;
import net.minecraft.core.Holder;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import net.minecraft.world.effect.MobEffect;

/** Textures and sprites of the game in the GUI. */
public final class GuiImages {
    private GuiImages() {
    }

    /** The region {@code u, v, w, h} of a texture at the origin of the current transform, one unit per texel. */
    public static void texture(GuiGraphicsExtractor context, Identifier id, int w, int h, int u, int v, int textureW, int textureH, float alpha) {
        context.blit(GuiPipeline.TEXTURED, id, 0, 0, u, v, w, h, w, h, textureW, textureH, ARGB.white(alpha));
    }

    /** A sprite of the GUI atlas. */
    public static void sprite(GuiGraphicsExtractor context, Identifier id, int x, int y, int w, int h, float alpha) {
        context.blitSprite(GuiPipeline.TEXTURED, id, x, y, w, h, alpha);
    }

    /** The icon of a potion effect. */
    public static void effect(GuiGraphicsExtractor context, Holder<MobEffect> effect, int x, int y, int size) {
        context.blitSprite(GuiPipeline.TEXTURED, Hud.getMobEffectSprite(effect), x, y, size, size);
    }
}
