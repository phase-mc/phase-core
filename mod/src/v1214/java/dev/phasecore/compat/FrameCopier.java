package dev.phasecore.compat;

//? if >=1.21.5 {
//? if <1.21.6 {
/*import com.mojang.blaze3d.buffers.BufferType;
import com.mojang.blaze3d.buffers.BufferUsage;
import com.mojang.blaze3d.opengl.GlStateManager;
import dev.phasecore.mixin.GlBufferAccessor;
import org.lwjgl.opengl.GL21;
*///?}
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.GpuDevice;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTexture;
//? if >=1.21.6
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.textures.TextureFormat;
//? if <1.21.9
/*import com.mojang.blaze3d.vertex.VertexFormat;*/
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
    //? if >=1.21.6 {
    private final GpuTextureView view;
    //?} else
    /*private final GpuTexture view;*/

    public FrameCopier(int width, int height) {
        this.width = width;
        this.height = height;
        GpuDevice device = RenderSystem.getDevice();
        //? if >=1.21.6 {
        picture = device.createTexture("Phase clip", GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_COPY_SRC,
                TextureFormat.RGBA8, width, height, 1, 1);
        view = device.createTextureView(picture);
        //?} else {
        /*picture = device.createTexture("Phase clip", TextureFormat.RGBA8, width, height, 1);
        view = picture;
        *///?}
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
        try (RenderPass pass = encoder.createRenderPass(/*? if >=1.21.6 {*/() -> "Phase clip", /*?}*/view, OptionalInt.empty())) {
            // the game scales its frames for a profiler with this very pipeline: it does not blend
            pass.setPipeline(RenderPipelines.TRACY_BLIT);
            //? if >=1.21.11 {
            /*pass.bindTexture("InSampler", target.getColorTextureView(), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
            *///?} else if >=1.21.6 {
            pass.bindSampler("InSampler", target.getColorTextureView());
            //?} else
            /*pass.bindSampler("InSampler", target.getColorTexture());*/
            //? if >=1.21.9 {
            pass.draw(0, 3);
            //?} else {
            /*// here the pipeline still takes the corners of the picture from a buffer
            RenderSystem.AutoStorageIndexBuffer order = RenderSystem.getSequentialBuffer(VertexFormat.Mode.QUADS);
            pass.setVertexBuffer(0, RenderSystem.getQuadVertexBuffer());
            pass.setIndexBuffer(order.getBuffer(6), order.type());
            pass.drawIndexed(/^? if >=1.21.6 {^/0, 0, 6, 1/^?} else {^//^0, 6^//^?}^/);
            *///?}
        }
        //? if <1.21.11
        target.setFilterMode(before);
        copy.arrived = false;
        encoder.copyTextureToBuffer(picture, copy.buffer, 0, () -> copy.arrived = true, 0);
    }

    public void close() {
        //? if >=1.21.6
        view.close();
        picture.close();
    }

    public static final class Copy {
        private final GpuBuffer buffer;
        //? if >=1.21.6 {
        private GpuBuffer.MappedView mapped;
        //?} else
        /*private GpuBuffer.ReadView mapped;*/
        private boolean arrived = true;

        private Copy(int size) {
            //? if >=1.21.6 {
            buffer = RenderSystem.getDevice().createBuffer(() -> "Phase clip", GpuBuffer.USAGE_MAP_READ | GpuBuffer.USAGE_COPY_DST, size);
            //?} else
            /*buffer = RenderSystem.getDevice().createBuffer(() -> "Phase clip", BufferType.PIXEL_PACK, BufferUsage.STREAM_READ, size);*/
        }

        public boolean arrived() {
            return arrived;
        }

        public ByteBuffer map() {
            //? if >=1.21.6 {
            mapped = RenderSystem.getDevice().createCommandEncoder().mapBuffer(buffer, true, false);
            //?} else {
            /*mapped = RenderSystem.getDevice().createCommandEncoder().readBuffer(buffer);
            // the game leaves the buffer chosen, and then every other reading of pixels would go into it
            GlStateManager._glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, 0);
            *///?}
            return mapped.data();
        }

        public void unmap() {
            // the game lets go of the chosen buffer, whichever it is by now
            //? if <1.21.6
            /*GlStateManager._glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, ((GlBufferAccessor) buffer).phasecore$handle());*/
            mapped.close();
            //? if <1.21.6
            /*GlStateManager._glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, 0);*/
            mapped = null;
        }

        public void close() {
            buffer.close();
        }
    }
}
//?}
