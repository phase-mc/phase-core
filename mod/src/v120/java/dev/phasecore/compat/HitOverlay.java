package dev.phasecore.compat;

//? if <1.21.4 {
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import dev.phasecore.mixin.OverlayTextureAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import org.lwjgl.opengl.GL13;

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
                image.setPixelRGBA(x, y, abgr);
            }
        }
        RenderSystem.activeTexture(GL13.GL_TEXTURE1);
        texture.bind();
        image.upload(0, 0, 0, 0, 0, image.getWidth(), image.getHeight(), false, true, false, false);
        RenderSystem.activeTexture(GL13.GL_TEXTURE0);
    }
}
//?}
