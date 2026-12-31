package dev.phasecore.compat;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.GpuDevice;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.textures.TextureFormat;
import net.minecraft.client.renderer.RenderPipelines;

import java.nio.ByteBuffer;
import java.util.OptionalInt;

/** Copies the frame of the game, scaled to a size, into memory the processor can read. Render thread only. */
public final class FrameCopier {
    /** Blue comes first in the pixels. */
    public static final boolean BGRA = false;

    private final int width;
    private final int height;
    private final GpuTexture picture;
    private final GpuTextureView view;

    public FrameCopier(int width, int height) {
        this.width = width;
        this.height = height;
        GpuDevice device = RenderSystem.getDevice();
        picture = device.createTexture("Phase clip", GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_COPY_SRC,
                TextureFormat.RGBA8, width, height, 1, 1);
        view = device.createTextureView(picture);
    }

    public Copy copy() {
        return new Copy(width * height * 4);
    }

    public void start(RenderTarget target, Copy copy) {
        CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
        //? if <1.21.11 {
        FilterMode before = target.filterMode;
        target.setFilterMode(FilterMode.LINEAR);
        //?}
        try (RenderPass pass = encoder.createRenderPass(() -> "Phase clip", view, OptionalInt.empty())) {
            // the game scales its frames for a profiler with this very pipeline: it does not blend
            pass.setPipeline(RenderPipelines.TRACY_BLIT);
            //? if >=1.21.11 {
            /*pass.bindTexture("InSampler", target.getColorTextureView(), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
            *///?} else
            pass.bindSampler("InSampler", target.getColorTextureView());
            pass.draw(0, 3);
        }
        //? if <1.21.11
        target.setFilterMode(before);
        copy.arrived = false;
        encoder.copyTextureToBuffer(picture, copy.buffer, 0, () -> copy.arrived = true, 0);
    }

    public void close() {
        view.close();
        picture.close();
    }

    public static final class Copy {
        private final GpuBuffer buffer;
        private GpuBuffer.MappedView mapped;
        private boolean arrived = true;

        private Copy(int size) {
            buffer = RenderSystem.getDevice().createBuffer(() -> "Phase clip", GpuBuffer.USAGE_MAP_READ | GpuBuffer.USAGE_COPY_DST, size);
        }

        public boolean arrived() {
            return arrived;
        }

        public ByteBuffer map() {
            mapped = RenderSystem.getDevice().createCommandEncoder().mapBuffer(buffer, true, false);
            return mapped.data();
        }

        public void unmap() {
            mapped.close();
            mapped = null;
        }

        public void close() {
            buffer.close();
        }
    }
}
