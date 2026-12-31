package dev.phasecore.compat;

//? if <1.21.4
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
//? if >=1.21.4 {
/*import net.minecraft.client.renderer.RenderType;
import net.minecraft.util.ARGB;
*///?} else
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.effect.MobEffect;

/** Textures and sprites of the game in the GUI. */
public final class GuiImages {
    private GuiImages() {
    }

    /** The region {@code u, v, w, h} of a texture at the origin of the current transform, one unit per texel. */
    public static void texture(GuiGraphics context, ResourceLocation id, int w, int h, int u, int v, int textureW, int textureH, float alpha) {
        //? if >=1.21.4 {
        /*context.blit(RenderType::guiTextured, id, 0, 0, u, v, w, h, w, h, textureW, textureH, ARGB.white(alpha));
        *///?} else {
        RenderSystem.enableBlend();
        context.setColor(1f, 1f, 1f, alpha);
        context.blit(id, 0, 0, w, h, u, v, w, h, textureW, textureH);
        context.setColor(1f, 1f, 1f, 1f);
        RenderSystem.disableBlend();
        //?}
    }

    //? if >=1.21 {
    /** A sprite of the GUI atlas. */
    public static void sprite(GuiGraphics context, ResourceLocation id, int x, int y, int w, int h, float alpha) {
        //? if >=1.21.4 {
        /*context.blitSprite(RenderType::guiTextured, id, x, y, w, h, ARGB.white(alpha));
        *///?} else {
        TextureAtlasSprite sprite = Minecraft.getInstance().getGuiSprites().getSprite(id);
        context.blit(x, y, 0, w, h, sprite, 1f, 1f, 1f, alpha);
        //?}
    }
    //?}

    /** The icon of a potion effect. */
    public static void effect(GuiGraphics context, Holder<MobEffect> effect, int x, int y, int size) {
        //? if >=1.21.4 {
        /*context.blitSprite(RenderType::guiTextured, Minecraft.getInstance().getMobEffectTextures().get(effect), x, y, size, size);
        *///?} else
        context.blit(x, y, 0, size, size, Minecraft.getInstance().getMobEffectTextures().get(effect));
    }
}
