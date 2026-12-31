package dev.phasecore.compat;

import com.mojang.blaze3d.platform.NativeImage;
import dev.phasecore.mixin.OverlayTextureAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;

/** The part of the game's overlay texture that colours an entity after a hit. */
public final class HitOverlay {
    private HitOverlay() {
    }

    /** Fills it with one colour, 0xAABBGGRR; must run on the render thread. */
    public static void paint(Minecraft client, int abgr) {
        DynamicTexture texture = ((OverlayTextureAccessor) client.gameRenderer.overlayTexture()).phasecore$texture();
        NativeImage image = texture.getPixels();
        if (image == null) {
            return;
        }
        for (int y = 0; y < 8; y++) {
            for (int x = 0; x < 16; x++) {
                //? if >=1.21.5 {
                image.setPixelABGR(x, y, abgr);
                //?} else
                /*image.setPixel(x, y, net.minecraft.util.ARGB.fromABGR(abgr));*/
            }
        }
        texture.upload();
    }
}
