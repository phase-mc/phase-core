package dev.phasecore.compat;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
//? if >=26.4 {
/*import net.minecraft.client.renderer.texture.TextureResources;
import net.minecraft.util.ARGB;
*///?}

/**
 * The texture that colours an entity after a hit. Since 26.4 the game seals its own right after making it, so a painted one
 * of ours takes its place. It belongs to the game's object (see OverlayTextureMixin) and is freed together with it.
 */
public final class HitOverlay {
    private HitOverlay() {
    }

    //? if >=26.4 {
    /*// The red of the game, 0xAABBGGRR: with it the game's own texture is used.
    private static final int GAME_ABGR = 0xB20000FF;

    // The game's overlay texture, able to hold a painted one.
    public interface Holder {
        // Draws with this texture from now on and frees the one before it; null goes back to the game's own.
        void phasecore$paint(TextureResources painted);
    }

    // Fills it with one colour, 0xAABBGGRR; must run on the render thread.
    public static void paint(Minecraft client, int abgr) {
        // always a new texture: one made earlier is never written to, so it does not matter who has closed it
        ((Holder) client.gameRenderer.overlayTexture()).phasecore$paint(abgr == GAME_ABGR ? null : texture(abgr));
    }

    private static TextureResources texture(int abgr) {
        try (NativeImage image = new NativeImage(16, 16, false)) {
            for (int x = 0; x < 16; x++) {
                // the other half, the white flash, is the same as in the game's texture
                int white = ARGB.white((int) ((1f - x / 15f * 0.75f) * 255f));
                for (int y = 0; y < 16; y++) {
                    if (y < 8) {
                        image.setPixelABGR(x, y, abgr);
                    } else {
                        image.setPixel(x, y, white);
                    }
                }
            }
            return TextureResources.from2dImage(() -> "Phase hit colour", image);
        }
    }
    *///?} else {
    /** The game's overlay texture. */
    public interface Holder {
        net.minecraft.client.renderer.texture.DynamicTexture phasecore$texture();
    }

    /** Fills it with one colour, 0xAABBGGRR; must run on the render thread. */
    public static void paint(Minecraft client, int abgr) {
        net.minecraft.client.renderer.texture.DynamicTexture texture = ((Holder) client.gameRenderer.overlayTexture()).phasecore$texture();
        NativeImage image = texture.getPixels();
        for (int y = 0; y < 8; y++) {
            for (int x = 0; x < 16; x++) {
                image.setPixelABGR(x, y, abgr);
            }
        }
        texture.upload();
    }
    //?}
}
