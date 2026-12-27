package dev.phasecore.compat;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.DepthTestFunction;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.rendertype.LayeringTransform;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.resources.Identifier;

/** The render layers of {@code WorldLayers}, where each one is described. */
public final class LayerTypes {
    public static final RenderType QUADS = quads("quads", quadPipeline("quads"), true);
    public static final RenderType QUADS_DEPTH = quads("quads_depth",
            quadPipeline("quads_depth").withoutBlend().withDepthWrite(true).withColorWrite(false, false), false);
    public static final RenderType QUADS_WALLS = quads("quads_walls",
            quadPipeline("quads_walls").withDepthTestFunction(DepthTestFunction.NO_DEPTH_TEST), true);
    public static final RenderType SOLID = RenderType.create("phase_core_solid", RenderSetup.builder(ShaderPrograms.basic(
            RenderPipelines.register(quadPipeline("solid").withoutBlend().withDepthWrite(true).build()))).createRenderSetup());

    private LayerTypes() {
    }

    private static Identifier id(String name) {
        return Identifier.fromNamespaceAndPath("phase-core", "pipeline/" + name);
    }

    /** Flat colours over the world: blended, seen from both sides, without a trace in the depth buffer. */
    private static RenderPipeline.Builder quadPipeline(String name) {
        return RenderPipeline.builder(RenderPipelines.DEBUG_FILLED_SNIPPET).withLocation(id(name)).withCull(false);
    }

    private static RenderType quads(String name, RenderPipeline.Builder pipeline, boolean sorted) {
        RenderSetup.RenderSetupBuilder setup = RenderSetup.builder(ShaderPrograms.basic(RenderPipelines.register(pipeline.build())))
                .setLayeringTransform(LayeringTransform.VIEW_OFFSET_Z_LAYERING);
        return RenderType.create("phase_core_" + name, (sorted ? setup.sortOnUpload() : setup).createRenderSetup());
    }

    /** The game's own line layer. The width belongs to every vertex here. */
    public static RenderType lines(float pixels) {
        return RenderTypes.lines();
    }

    /** One end of a line, {@code pixels} physical pixels wide. */
    public static void lineVertex(VertexConsumer v, PoseStack.Pose e, float x, float y, float z, float dx, float dy, float dz, float pixels,
                                  int color) {
        v.addVertex(e, x, y, z).setColor(color).setNormal(e, dx, dy, dz).setLineWidth(pixels);
    }
}
