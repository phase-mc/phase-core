package dev.phasecore.compat;

//? if >=1.21.5 {
//? if >=1.21.6
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.DepthTestFunction;
import com.mojang.blaze3d.shaders.UniformType;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.GpuDevice;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
//? if >=1.21.11
/*import com.mojang.blaze3d.textures.FilterMode;*/
import com.mojang.blaze3d.textures.GpuTexture;
//? if >=1.21.6
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.resources.ResourceLocation;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.OptionalInt;

/** Mixes the frame of the game with the frames before it, on the graphics card. Render thread only. */
public final class FrameBlend {
    /** Compiled when it is first used, not with the pipelines the game cannot start without. */
    private static final RenderPipeline PIPELINE = RenderPipeline.builder()
            .withLocation(ResourceLocation.fromNamespaceAndPath("phase-core", "pipeline/motion_blur"))
            //? if >=1.21.9 {
            .withVertexShader("core/screenquad")
            .withVertexFormat(DefaultVertexFormat.EMPTY, VertexFormat.Mode.TRIANGLES)
            //?} else {
            /*.withVertexShader("core/blit_screen")
            .withVertexFormat(DefaultVertexFormat.POSITION, VertexFormat.Mode.QUADS)
            *///?}
            .withFragmentShader(ResourceLocation.fromNamespaceAndPath("phase-core", "core/motion_blur"))
            .withSampler("InSampler")
            .withSampler("HistorySampler")
            //? if >=1.21.6 {
            .withUniform("MotionBlur", UniformType.UNIFORM_BUFFER)
            //?} else {
            /*.withUniform("Keep", UniformType.FLOAT)
            .withShaderDefine("PLAIN_UNIFORM")
            *///?}
            .withoutBlend()
            .withDepthWrite(false)
            .withDepthTestFunction(DepthTestFunction.NO_DEPTH_TEST)
            .build();
    private static final int UNIFORM_SIZE = 16;

    //? if >=1.21.6
    private final GpuBuffer uniform;
    private final ByteBuffer values = ByteBuffer.allocateDirect(UNIFORM_SIZE).order(ByteOrder.nativeOrder());
    private Picture history;
    private Picture result;
    private int width;
    private int height;

    public FrameBlend() {
        //? if >=1.21.6
        uniform = RenderSystem.getDevice().createBuffer(() -> "Phase motion blur", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, UNIFORM_SIZE);
    }

    /**
     * Leaves the mixed frame in the target and remembers it for the next one.
     *
     * @param keep share of the frames before in the new one
     * @param fresh the frames before do not belong to this picture: only remember it
     */
    public void blend(RenderTarget target, float keep, boolean fresh) {
        GpuTexture frame = target.getColorTexture();
        if (result == null || width != target.width || height != target.height) {
            free();
            width = target.width;
            height = target.height;
            history = new Picture(frame, width, height);
            result = new Picture(frame, width, height);
            fresh = true;
        }
        CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
        if (fresh) {
            encoder.copyTextureToTexture(frame, history.texture, 0, 0, 0, 0, 0, width, height);
            return;
        }
        draw(encoder, target, keep);
        encoder.copyTextureToTexture(result.texture, frame, 0, 0, 0, 0, 0, width, height);
        Picture old = history;
        history = result;
        result = old;
    }

    private void draw(CommandEncoder encoder, RenderTarget target, float keep) {
        //? if >=1.21.6
        encoder.writeToBuffer(uniform.slice(), values.putFloat(0, keep).rewind());
        try (RenderPass pass = encoder.createRenderPass(/*? if >=1.21.6 {*/() -> "Phase motion blur", /*?}*/result.view, OptionalInt.empty())) {
            pass.setPipeline(PIPELINE);
            //? if >=1.21.11 {
            /*var sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
            pass.bindTexture("InSampler", target.getColorTextureView(), sampler);
            pass.bindTexture("HistorySampler", history.view, sampler);
            *///?} else {
            pass.bindSampler("InSampler", target./*? if >=1.21.6 {*/getColorTextureView()/*?} else {*//*getColorTexture()*//*?}*/);
            pass.bindSampler("HistorySampler", history.view);
            //?}
            //? if >=1.21.6 {
            pass.setUniform("MotionBlur", uniform);
            //?} else
            /*pass.setUniform("Keep", keep);*/
            //? if >=1.21.9 {
            pass.draw(0, 3);
            //?} else {
            /*RenderSystem.AutoStorageIndexBuffer order = RenderSystem.getSequentialBuffer(VertexFormat.Mode.QUADS);
            pass.setVertexBuffer(0, RenderSystem.getQuadVertexBuffer());
            pass.setIndexBuffer(order.getBuffer(6), order.type());
            pass.drawIndexed(/^? if >=1.21.6 {^/0, 0, 6, 1/^?} else {^//^0, 6^//^?}^/);
            *///?}
        }
    }

    private void free() {
        if (history != null) {
            history.close();
            history = null;
        }
        // may be missing when the graphics card had no memory for the second picture
        if (result != null) {
            result.close();
            result = null;
        }
    }

    public void close() {
        free();
        //? if >=1.21.6
        uniform.close();
    }

    private static final class Picture {
        private final GpuTexture texture;
        //? if >=1.21.6 {
        private final GpuTextureView view;
        //?} else
        /*private final GpuTexture view;*/

        private Picture(GpuTexture like, int width, int height) {
            GpuDevice device = RenderSystem.getDevice();
            //? if >=1.21.6 {
            texture = device.createTexture("Phase motion blur", GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_TEXTURE_BINDING
                    | GpuTexture.USAGE_COPY_SRC | GpuTexture.USAGE_COPY_DST, like.getFormat(), width, height, 1, 1);
            view = device.createTextureView(texture);
            //?} else {
            /*texture = device.createTexture("Phase motion blur", like.getFormat(), width, height, 1);
            texture.setTextureFilter(com.mojang.blaze3d.textures.FilterMode.NEAREST, false);
            view = texture;
            *///?}
        }

        private void close() {
            //? if >=1.21.6
            view.close();
            texture.close();
        }
    }
}
//?}
