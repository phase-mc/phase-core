package dev.phasecore.compat;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
//? if >=26.2 {
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import net.minecraft.client.renderer.BindGroupLayouts;
//?} else {
/*import com.mojang.blaze3d.shaders.UniformType;
import com.mojang.blaze3d.vertex.VertexFormat;
*///?}
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.rendertype.LayeringTransform;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.resources.Identifier;
//? if >=26.3 {
/*import net.minecraft.client.renderer.oit.OitStage;
*///?}
//? if >=26.3 && <26.4 {
/*import net.minecraft.client.renderer.oit.OitPipelineSet;
*///?}
//? if >=26.2 && <26.4 {
import com.mojang.renderpearl.api.GpuFormat;
//?}

import java.util.Optional;
//? if >=26.3 {
/*import java.util.function.Function;
*///?}

/**
 * The render layers of {@code WorldLayers}, where each one is described. Nearer is greater in the depth buffer here. With
 * the better transparency of 26.3 every see-through layer is drawn in three stages, each with a pipeline of its own.
 */
public final class LayerTypes {
    /** Nearer to the eye: the game keeps its depth the other way round since 26.2. */
    //? if >=26.2 {
    private static final CompareOp NEARER = CompareOp.GREATER_THAN_OR_EQUAL;
    //?} else
    /*private static final CompareOp NEARER = CompareOp.LESS_THAN_OR_EQUAL;*/
    private static final DepthStencilState TESTED = new DepthStencilState(NEARER, false);
    private static final DepthStencilState WRITTEN = new DepthStencilState(NEARER, true);
    private static final DepthStencilState IGNORED = new DepthStencilState(CompareOp.ALWAYS_PASS, false);
    private static final ColorTargetState BLENDED = new ColorTargetState(BlendFunction.TRANSLUCENT);
    //? if >=26.4 || <26.2 {
    /*private static final ColorTargetState UNSEEN = new ColorTargetState(Optional.of(BlendFunction.TRANSLUCENT), 0);
    *///?} else {
    private static final ColorTargetState UNSEEN = new ColorTargetState(Optional.of(BlendFunction.TRANSLUCENT), GpuFormat.RGBA8_UNORM, 0);
    //?}

    public static final RenderType QUADS = quads("quads", staged("quads", TESTED), true);
    /** Blended in name only, so that it goes right after the shape itself; no colour is written. */
    public static final RenderType QUADS_DEPTH = quads("quads_depth",
            once(quadPipeline("quads_depth").withColorTargetState(UNSEEN).withDepthStencilState(WRITTEN)), false);
    public static final RenderType QUADS_WALLS = quads("quads_walls", staged("quads_walls", IGNORED), true);
    public static final RenderType SOLID = RenderType.create("phase_core_solid", setup(
            once(quadPipeline("solid").withColorTargetState(ColorTargetState.DEFAULT).withDepthStencilState(WRITTEN))).createRenderSetup());

    private LayerTypes() {
    }

    /** Flat colours over the world, seen from both sides. */
    private static RenderPipeline.Builder quadPipeline(String name) {
        return RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET)
                .withLocation(Identifier.fromNamespaceAndPath("phase-core", "pipeline/" + name))
                //? if >=26.2 {
                .withBindGroupLayout(BindGroupLayouts.PROJECTION)
                .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
                .withVertexBinding(0, DefaultVertexFormat.POSITION_COLOR)
                .withPrimitiveTopology(PrimitiveTopology.QUADS)
                //?} else {
                /*.withUniform("DynamicTransforms", UniformType.UNIFORM_BUFFER)
                .withUniform("Projection", UniformType.UNIFORM_BUFFER)
                .withVertexFormat(DefaultVertexFormat.POSITION_COLOR, VertexFormat.Mode.QUADS)
                *///?}
                .withVertexShader("core/position_color")
                .withFragmentShader("core/position_color")
                .withCull(false);
    }

    //? if >=26.3 {
    /*/^* A layer without the stages of the better transparency. ^/
    private static Function<OitStage, RenderPipeline> once(RenderPipeline.Builder builder) {
        RenderPipeline pipeline = ShaderPrograms.basic(builder.build());
        return stage -> stage == null ? pipeline : null;
    }

    private static Function<OitStage, RenderPipeline> staged(String name, DepthStencilState depth) {
        RenderPipeline plain = ShaderPrograms.basic(quadPipeline(name).withColorTargetState(BLENDED).withDepthStencilState(depth).build());
        RenderPipeline bounds = stage(name + "_bounds", RenderPipelines.OIT_DEPTH_BOUNDS_SNIPPET, depth);
        RenderPipeline transmittance = stage(name + "_transmittance", RenderPipelines.OIT_TRANSMITTANCE_SNIPPET, depth);
        RenderPipeline accumulate = stage(name + "_accumulate", RenderPipelines.OIT_ACCUMULATE_SNIPPET, depth);
        return stage -> stage == null ? plain : switch (stage) {
            case DEPTH_BOUNDS -> bounds;
            case TRANSMITTANCE -> transmittance;
            case ACCUMULATE -> accumulate;
        };
    }

    private static RenderPipeline stage(String name, RenderPipeline.Snippet snippet, DepthStencilState depth) {
        return quadPipeline(name).withSnippet(snippet).withDepthStencilState(depth).build();
    }

    private static RenderSetup.RenderSetupBuilder setup(Function<OitStage, RenderPipeline> pipelines) {
        //? if >=26.4 {
        /^return RenderSetup.builder(pipelines);
        ^///?} else {
        RenderSetup.RenderSetupBuilder setup = RenderSetup.builder(pipelines.apply(null));
        RenderPipeline bounds = pipelines.apply(OitStage.DEPTH_BOUNDS);
        return bounds == null ? setup : setup.setOitPipelines(
                new OitPipelineSet(bounds, pipelines.apply(OitStage.TRANSMITTANCE), pipelines.apply(OitStage.ACCUMULATE)));
        //?}
    }

    private static RenderType quads(String name, Function<OitStage, RenderPipeline> pipelines, boolean sorted) {
        RenderSetup.RenderSetupBuilder setup = setup(pipelines).setLayeringTransform(LayeringTransform.VIEW_OFFSET_Z_LAYERING);
        return RenderType.create("phase_core_" + name, (sorted ? setup.sortOnUpload() : setup).createRenderSetup());
    }

    /^* The bare depth has no place among the stages of the better transparency. ^/
    static boolean skipped(RenderType layer, Minecraft client) {
        return layer == QUADS_DEPTH && client.gameRenderer.useImprovedTransparency();
    }
    *///?} else {
    private static RenderPipeline once(RenderPipeline.Builder builder) {
        return ShaderPrograms.basic(builder.build());
    }

    private static RenderPipeline staged(String name, DepthStencilState depth) {
        return once(quadPipeline(name).withColorTargetState(BLENDED).withDepthStencilState(depth));
    }

    private static RenderSetup.RenderSetupBuilder setup(RenderPipeline pipeline) {
        return RenderSetup.builder(pipeline);
    }

    private static RenderType quads(String name, RenderPipeline pipeline, boolean sorted) {
        RenderSetup.RenderSetupBuilder setup = setup(pipeline).setLayeringTransform(LayeringTransform.VIEW_OFFSET_Z_LAYERING);
        return RenderType.create("phase_core_" + name, (sorted ? setup.sortOnUpload() : setup).createRenderSetup());
    }

    static boolean skipped(RenderType layer, Minecraft client) {
        return false;
    }
    //?}

    static boolean isLines(RenderType layer) {
        return layer == lines(1f);
    }

    /** The game's own line layer. The width belongs to every vertex here. */
    public static RenderType lines(float pixels) {
        //? if >=26.3 {
        /*return RenderTypes.linesTranslucentNoDepthWrite();
        *///?} else {
        return RenderTypes.linesTranslucent();
        //?}
    }

    /** One end of a line, {@code pixels} physical pixels wide. */
    public static void lineVertex(VertexConsumer v, PoseStack.Pose e, float x, float y, float z, float dx, float dy, float dz, float pixels,
                                  int color) {
        v.addVertex(e, x, y, z).setColor(color).setNormal(e, dx, dy, dz).setLineWidth(pixels);
    }
}
