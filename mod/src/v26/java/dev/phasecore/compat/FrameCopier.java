package dev.phasecore.compat;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
//? if >=26.4 {
/*import net.minecraft.client.renderer.RenderPassLayouts;
*///?}
import net.minecraft.client.renderer.RenderPipelines;

import java.nio.ByteBuffer;
//? if <26.4 {
import java.util.Optional;
//?}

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
                GpuFormat.RGBA8_UNORM, width, height, 1, 1);
        view = device.createTextureView(picture);
    }

    public Copy copy() {
        return new Copy(width * height * 4);
    }

    public void start(RenderTarget target, Copy copy) {
        CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
        // the game scales its frames for a profiler with this very pipeline: it does not blend
        //? if >=26.4 {
        /*try (RenderPass pass = encoder.createRenderPass(() -> "Phase clip", RenderPassLayouts.COLOR_ONLY, view)) {
            RenderSystem.bindDefaultUniforms(pass);
            pass.setPipeline(RenderSystem.getCompiledPipeline(RenderPipelines.TRACY_BLIT, pass.activeSubpass()));
        *///?} else if >=26.3 {
        /*try (RenderPass pass = encoder.createRenderPass(() -> "Phase clip", view, Optional.empty())) {
            RenderSystem.bindDefaultUniforms(pass);
            pass.setPipeline(RenderSystem.getCompiledPipeline(RenderPipelines.TRACY_BLIT));
        *///?} else {
        try (RenderPass pass = encoder.createRenderPass(() -> "Phase clip", view, Optional.empty())) {
            RenderSystem.bindDefaultUniforms(pass);
            pass.setPipeline(RenderPipelines.TRACY_BLIT);
        //?}
            //? if >=26.3 {
            /*pass.setUniform("InSampler", target.getColorTextureView(), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
            *///?} else {
            pass.bindTexture("InSampler", target.getColorTextureView(), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
            //?}
            pass.draw(3, 1, 0, 0);
        }
        copy.arrived = false;
        //? if >=26.4 {
        /*encoder.copyTextureToBuffer(picture, copy.buffer, 0, 0);
        RenderSystem.queueFencedTask(() -> copy.arrived = true);
        *///?} else {
        encoder.copyTextureToBuffer(picture, copy.buffer, 0, () -> copy.arrived = true, 0);
        //?}
    }

    public void close() {
        view.close();
        picture.close();
    }

    public static final class Copy {
        private final GpuBuffer buffer;
        private GpuBufferSlice.MappedView mapped;
        private boolean arrived = true;

        private Copy(int size) {
            buffer = RenderSystem.getDevice().createBuffer(() -> "Phase clip", GpuBuffer.USAGE_MAP_READ | GpuBuffer.USAGE_COPY_DST, size);
        }

        public boolean arrived() {
            return arrived;
        }

        public ByteBuffer map() {
            mapped = buffer.map(true, false);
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
