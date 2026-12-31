package dev.phasecore.compat;

//? if >=1.21.5 && <1.21.11 {
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.DepthTestFunction;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;

import java.util.OptionalDouble;

/** The render layers of {@code WorldLayers}, where each one is described. */
public abstract class LayerTypes extends RenderType {
    private static final int BUFFER = 1536;
    private static final int MAX_HALF_PIXELS = 32;
    private static final RenderType[] LINES_BY_WIDTH = new RenderType[MAX_HALF_PIXELS + 1];

    public static final RenderType QUADS = quads("quads", quadPipeline("quads"), true);
    public static final RenderType QUADS_DEPTH = quads("quads_depth",
            quadPipeline("quads_depth").withoutBlend().withDepthWrite(true).withColorWrite(false, false), false);
    public static final RenderType QUADS_WALLS = quads("quads_walls",
            quadPipeline("quads_walls").withDepthTestFunction(DepthTestFunction.NO_DEPTH_TEST), true);
    public static final RenderType SOLID = RenderType.create("phase_core_solid", BUFFER, false, false, ShaderPrograms.basic(
            RenderPipelines.register(quadPipeline("solid").withoutBlend().withDepthWrite(true).build())),
            CompositeState.builder().createCompositeState(false));

    /** Never called; the class needs the protected parts of its parent. */
    private LayerTypes(String name, int size, boolean crumbling, boolean sorted, Runnable start, Runnable end) {
        super(name, size, crumbling, sorted, start, end);
    }

    /** Flat colours over the world: blended, seen from both sides, without a trace in the depth buffer. */
    private static RenderPipeline.Builder quadPipeline(String name) {
        return RenderPipeline.builder(RenderPipelines.DEBUG_FILLED_SNIPPET)
                .withLocation(ResourceLocation.fromNamespaceAndPath("phase-core", "pipeline/" + name)).withCull(false);
    }

    private static RenderType quads(String name, RenderPipeline.Builder pipeline, boolean sorted) {
        return RenderType.create("phase_core_" + name, BUFFER, false, sorted, ShaderPrograms.basic(RenderPipelines.register(pipeline.build())),
                CompositeState.builder().setLayeringState(VIEW_OFFSET_Z_LAYERING).createCompositeState(false));
    }

    /** The game's own line layer with a chosen width in physical pixels, rounded to halves. */
    public static RenderType lines(float pixels) {
        int half = Math.max(1, Math.min(MAX_HALF_PIXELS, Math.round(pixels * 2f)));
        RenderType layer = LINES_BY_WIDTH[half];
        if (layer == null) {
            layer = RenderType.create("phase_core_lines_" + half, BUFFER, RenderPipelines.LINES, CompositeState.builder()
                    .setLineState(new RenderStateShard.LineStateShard(OptionalDouble.of(half / 2.0)))
                    .setLayeringState(VIEW_OFFSET_Z_LAYERING).setOutputState(ITEM_ENTITY_TARGET).createCompositeState(false));
            LINES_BY_WIDTH[half] = layer;
        }
        return layer;
    }

    /** One end of a line; the width is part of the layer here. */
    public static void lineVertex(VertexConsumer v, PoseStack.Pose e, float x, float y, float z, float dx, float dy, float dz, float pixels,
                                  int color) {
        v.addVertex(e, x, y, z).setColor(color).setNormal(e, dx, dy, dz);
    }
}
//?}
