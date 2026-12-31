package dev.phasecore.compat;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
//? if >=26.2 {
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
//?} else {
/*import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
*///?}
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
//? if >=26.4
/*import net.minecraft.client.renderer.RenderPassLayouts;*/
import net.minecraft.resources.Identifier;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
//? if >=26.2 && <26.4 {
import java.util.Optional;
//?}
//? if <26.2
/*import java.util.OptionalInt;*/

/** Mixes the frame of the game with the frames before it, on the graphics card. Render thread only. */
public final class FrameBlend {
    /** Compiled when it is first used, not with the pipelines the game cannot start without. */
    private static final RenderPipeline PIPELINE = RenderPipeline.builder()
            .withLocation(Identifier.fromNamespaceAndPath("phase-core", "pipeline/motion_blur"))
            .withVertexShader(/*? if >=26.4 {*//*"core/screentriangle"*//*?} else {*/"core/screenquad"/*?}*/)
            .withFragmentShader(Identifier.fromNamespaceAndPath("phase-core", "core/motion_blur_330"))
            //? if >=26.3 {
            /*.withBindGroupLayout(BindGroupLayout.builder()
                    .withUniform("InSampler", UniformType.COMBINED_IMAGE_SAMPLER)
                    .withUniform("HistorySampler", UniformType.COMBINED_IMAGE_SAMPLER)
                    .withUniform("MotionBlur", UniformType.UNIFORM_BUFFER).build())
            .withColorTargetState(com.mojang.renderpearl.api.pipeline.ColorTargetState.DEFAULT)
            .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
            *///?} else if >=26.2 {
            .withBindGroupLayout(BindGroupLayout.builder()
                    .withSampler("InSampler")
                    .withSampler("HistorySampler")
                    .withUniform("MotionBlur", UniformType.UNIFORM_BUFFER).build())
            .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
            //?} else {
            /*.withSampler("InSampler")
            .withSampler("HistorySampler")
            .withUniform("MotionBlur", UniformType.UNIFORM_BUFFER)
            .withVertexFormat(DefaultVertexFormat.EMPTY, VertexFormat.Mode.TRIANGLES)
            *///?}
            .build();
    private static final int UNIFORM_SIZE = 16;

    private final GpuBuffer uniform;
    private final ByteBuffer values = ByteBuffer.allocateDirect(UNIFORM_SIZE).order(ByteOrder.nativeOrder());
    private Picture history;
    private Picture result;
    private int width;
    private int height;

    public FrameBlend() {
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
        encoder.writeToBuffer(uniform.slice(), values.putFloat(0, keep).rewind());
        var sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
        //? if >=26.4 {
        /*try (RenderPass pass = encoder.createRenderPass(() -> "Phase motion blur", RenderPassLayouts.COLOR_ONLY, result.view)) {
            pass.setPipeline(RenderSystem.getCompiledPipeline(PIPELINE, pass.activeSubpass()));
        *///?} else if >=26.3 {
        /*try (RenderPass pass = encoder.createRenderPass(() -> "Phase motion blur", result.view, Optional.empty())) {
            pass.setPipeline(RenderSystem.getCompiledPipeline(PIPELINE));
        *///?} else if >=26.2 {
        try (RenderPass pass = encoder.createRenderPass(() -> "Phase motion blur", result.view, Optional.empty())) {
            pass.setPipeline(PIPELINE);
        //?} else {
        /*try (RenderPass pass = encoder.createRenderPass(() -> "Phase motion blur", result.view, OptionalInt.empty())) {
            pass.setPipeline(PIPELINE);
        *///?}
            //? if >=26.3 {
            /*pass.setUniform("InSampler", target.getColorTextureView(), sampler);
            pass.setUniform("HistorySampler", history.view, sampler);
            *///?} else {
            pass.bindTexture("InSampler", target.getColorTextureView(), sampler);
            pass.bindTexture("HistorySampler", history.view, sampler);
            //?}
            pass.setUniform("MotionBlur", uniform);
            //? if >=26.2 {
            pass.draw(3, 1, 0, 0);
            //?} else
            /*pass.draw(0, 3);*/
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
        uniform.close();
    }

    private static final class Picture {
        private final GpuTexture texture;
        private final GpuTextureView view;

        private Picture(GpuTexture like, int width, int height) {
            GpuDevice device = RenderSystem.getDevice();
            texture = device.createTexture("Phase motion blur", GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_TEXTURE_BINDING
                    | GpuTexture.USAGE_COPY_SRC | GpuTexture.USAGE_COPY_DST, like.getFormat(), width, height, 1, 1);
            view = device.createTextureView(texture);
        }

        private void close() {
            view.close();
            texture.close();
        }
    }
}
