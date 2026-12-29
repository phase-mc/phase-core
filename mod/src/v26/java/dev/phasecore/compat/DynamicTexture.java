package dev.phasecore.compat;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
//? if >=26.4 {
/*import net.minecraft.client.renderer.texture.ExternalTextureProvider;
import net.minecraft.client.renderer.texture.TextureResources;
*///?}

/** A texture made of an image of our own. It outlives a reload of the resource packs and is freed by {@link GameCompat#release}. */
//? if >=26.4 {
/*public final class DynamicTexture extends ExternalTextureProvider implements AutoCloseable {
    private final TextureResources resources;
    private boolean closed;

    private DynamicTexture(TextureResources resources) {
        super(resources);
        this.resources = resources;
    }

    // takes the image over: it lives on the graphics card from here on
    static DynamicTexture of(String name, NativeImage image, boolean smooth) {
        try (image) {
            return new DynamicTexture(TextureResources.from2dImage(() -> name, image,
                    RenderSystem.getSamplerCache().getRepeat(smooth ? FilterMode.LINEAR : FilterMode.NEAREST)));
        }
    }

    @Override
    public void close() {
        if (!closed) {
            closed = true;
            resources.close();
        }
    }
}
*///?} else {
public final class DynamicTexture extends net.minecraft.client.renderer.texture.DynamicTexture {
    private DynamicTexture(String name, NativeImage image) {
        super(() -> name, image);
    }

    /** Takes the image over. */
    static DynamicTexture of(String name, NativeImage image, boolean smooth) {
        DynamicTexture texture = new DynamicTexture(name, image);
        texture.sampler = RenderSystem.getSamplerCache().getRepeat(smooth ? FilterMode.LINEAR : FilterMode.NEAREST);
        return texture;
    }
}
//?}
