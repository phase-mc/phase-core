package dev.phasecore.compat;

//? if <1.21.5 {
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;

import java.util.OptionalDouble;

/** The render layers of {@code WorldLayers}, where each one is described. */
public final class LayerTypes extends RenderType {
    private static final int MAX_HALF_PIXELS = 32;
    private static final RenderType[] LINES_BY_WIDTH = new RenderType[MAX_HALF_PIXELS + 1];

    public static final RenderType QUADS = RenderType.create("phase_core_quads", DefaultVertexFormat.POSITION_COLOR, VertexFormat.Mode.QUADS, 1536,
            false, true, CompositeState.builder().setShaderState(POSITION_COLOR_SHADER).setLayeringState(VIEW_OFFSET_Z_LAYERING)
                    .setTransparencyState(TRANSLUCENT_TRANSPARENCY).setCullState(NO_CULL).setWriteMaskState(COLOR_WRITE).createCompositeState(false));

    public static final RenderType QUADS_DEPTH = RenderType.create("phase_core_quads_depth", DefaultVertexFormat.POSITION_COLOR,
            VertexFormat.Mode.QUADS, 1536, false, false, CompositeState.builder().setShaderState(POSITION_COLOR_SHADER)
                    .setLayeringState(VIEW_OFFSET_Z_LAYERING).setCullState(NO_CULL).setWriteMaskState(DEPTH_WRITE).createCompositeState(false));

    public static final RenderType QUADS_WALLS = RenderType.create("phase_core_quads_walls", DefaultVertexFormat.POSITION_COLOR,
            VertexFormat.Mode.QUADS, 1536, false, true, CompositeState.builder().setShaderState(POSITION_COLOR_SHADER)
                    .setLayeringState(VIEW_OFFSET_Z_LAYERING).setTransparencyState(TRANSLUCENT_TRANSPARENCY).setCullState(NO_CULL)
                    .setDepthTestState(NO_DEPTH_TEST).setWriteMaskState(COLOR_WRITE).createCompositeState(false));

    public static final RenderType SOLID = RenderType.create("phase_core_solid", DefaultVertexFormat.POSITION_COLOR, VertexFormat.Mode.QUADS, 1536,
            false, false, CompositeState.builder().setShaderState(POSITION_COLOR_SHADER).setCullState(NO_CULL).createCompositeState(false));

    /** Never called; the parent has no empty constructor and the class needs its protected parts. */
    private LayerTypes(String name, VertexFormat format, VertexFormat.Mode mode, int size, boolean crumbling, boolean translucent,
                       Runnable start, Runnable end) {
        super(name, format, mode, size, crumbling, translucent, start, end);
    }

    /** The game's own line layer with a chosen width in physical pixels, rounded to halves. */
    public static RenderType lines(float pixels) {
        int half = Math.max(1, Math.min(MAX_HALF_PIXELS, Math.round(pixels * 2f)));
        RenderType layer = LINES_BY_WIDTH[half];
        if (layer == null) {
            CompositeState state = CompositeState.builder().setShaderState(RENDERTYPE_LINES_SHADER)
                    .setLineState(new RenderStateShard.LineStateShard(OptionalDouble.of(half / 2.0)))
                    .setLayeringState(VIEW_OFFSET_Z_LAYERING).setTransparencyState(TRANSLUCENT_TRANSPARENCY).setOutputState(ITEM_ENTITY_TARGET)
                    .setWriteMaskState(COLOR_DEPTH_WRITE).setCullState(NO_CULL).createCompositeState(false);
            layer = RenderType.create("phase_core_lines_" + half, DefaultVertexFormat.POSITION_COLOR_NORMAL,
                    VertexFormat.Mode.LINES, 1536, state);
            LINES_BY_WIDTH[half] = layer;
        }
        return layer;
    }

    /** One end of a line; the width is part of the layer here. */
    public static void lineVertex(VertexConsumer v, PoseStack.Pose e, float x, float y, float z, float dx, float dy, float dz, float pixels,
                                  int color) {
        //? if >=1.21 {
        v.addVertex(e, x, y, z).setColor(color).setNormal(e, dx, dy, dz);
        //?} else {
        /*v.vertex(e.pose(), x, y, z).color(color).normal(e.normal(), dx, dy, dz).endVertex();
        *///?}
    }
}
//?}
