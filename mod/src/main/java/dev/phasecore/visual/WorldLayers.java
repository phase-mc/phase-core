package dev.phasecore.visual;

import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.RenderPhase;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.VertexFormat;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.Box;

import java.util.OptionalDouble;

/**
 * Layers for Phase marks in the world. All of them test depth, so nothing is seen through walls; the only exception is
 * the "through walls" option of the target mark, and that one exists only where the server rules allow it.
 */
public final class WorldLayers extends RenderLayer {
    private static final int MAX_HALF_PIXELS = 32;
    static final int SEGMENTS = 32;
    static final float[] SIN = new float[SEGMENTS + 1];
    static final float[] COS = new float[SEGMENTS + 1];

    static {
        for (int i = 0; i <= SEGMENTS; i++) {
            double a = Math.PI * 2 * i / SEGMENTS;
            SIN[i] = (float) Math.sin(a);
            COS[i] = (float) Math.cos(a);
        }
    }

    private static final RenderLayer[] LINES_BY_WIDTH = new RenderLayer[MAX_HALF_PIXELS + 1];
    private static final RenderLayer[] WALL_LINES_BY_WIDTH = new RenderLayer[MAX_HALF_PIXELS + 1];

    /** Flat translucent quads, pulled slightly towards the camera so they do not fight with the surface below. */
    static final RenderLayer QUADS = RenderLayer.of("phase_core_quads", VertexFormats.POSITION_COLOR, VertexFormat.DrawMode.QUADS, 1536,
            false, true, MultiPhaseParameters.builder().program(COLOR_PROGRAM).layering(VIEW_OFFSET_Z_LAYERING)
                    .transparency(TRANSLUCENT_TRANSPARENCY).cull(DISABLE_CULLING).writeMaskState(COLOR_MASK).build(false));

    /**
     * Only the depth of the same quads, drawn right after them under a shader pack. Packs lay clouds and distance fog over
     * the picture later and take the distance from the depth, so without it they cover the shape as if it were as far as
     * whatever is behind it.
     */
    static final RenderLayer QUADS_DEPTH = RenderLayer.of("phase_core_quads_depth", VertexFormats.POSITION_COLOR,
            VertexFormat.DrawMode.QUADS, 1536, false, false, MultiPhaseParameters.builder().program(COLOR_PROGRAM)
                    .layering(VIEW_OFFSET_Z_LAYERING).cull(DISABLE_CULLING).writeMaskState(DEPTH_MASK).build(false));

    /** The same quads without the depth test: the target mark through walls, where allowed. */
    static final RenderLayer QUADS_WALLS = RenderLayer.of("phase_core_quads_walls", VertexFormats.POSITION_COLOR,
            VertexFormat.DrawMode.QUADS, 1536, false, true, MultiPhaseParameters.builder().program(COLOR_PROGRAM)
                    .layering(VIEW_OFFSET_Z_LAYERING).transparency(TRANSLUCENT_TRANSPARENCY).cull(DISABLE_CULLING)
                    .depthTest(ALWAYS_DEPTH_TEST).writeMaskState(COLOR_MASK).build(false));

    /**
     * Solid shapes (the mascot): they write depth, so the near side of a round body always covers its far side, and
     * they test it like the rest of the world. No culling, so the winding of the faces does not matter.
     */
    static final RenderLayer SOLID = RenderLayer.of("phase_core_solid", VertexFormats.POSITION_COLOR, VertexFormat.DrawMode.QUADS, 1536,
            false, false, MultiPhaseParameters.builder().program(COLOR_PROGRAM).cull(DISABLE_CULLING).build(false));

    /** Never called; the parent has no empty constructor and the class needs its protected parts. */
    private WorldLayers(String name, VertexFormat format, VertexFormat.DrawMode mode, int size, boolean crumbling, boolean translucent,
                        Runnable start, Runnable end) {
        super(name, format, mode, size, crumbling, translucent, start, end);
    }

    /** The game's own line layer with a chosen width in physical pixels, rounded to halves. */
    public static RenderLayer lines(float pixels) {
        return lines(pixels, false);
    }

    /** Lines of a chosen width; {@code walls} drops the depth test (only for the allowed target mark). */
    static RenderLayer lines(float pixels, boolean walls) {
        int half = Math.max(1, Math.min(MAX_HALF_PIXELS, Math.round(pixels * 2f)));
        RenderLayer[] cache = walls ? WALL_LINES_BY_WIDTH : LINES_BY_WIDTH;
        RenderLayer layer = cache[half];
        if (layer == null) {
            MultiPhaseParameters.Builder b = MultiPhaseParameters.builder().program(LINES_PROGRAM)
                    .lineWidth(new RenderPhase.LineWidth(OptionalDouble.of(half / 2.0)))
                    .layering(VIEW_OFFSET_Z_LAYERING).transparency(TRANSLUCENT_TRANSPARENCY).target(ITEM_ENTITY_TARGET)
                    .writeMaskState(walls ? COLOR_MASK : ALL_MASK).cull(DISABLE_CULLING);
            if (walls) {
                b.depthTest(ALWAYS_DEPTH_TEST);
            }
            layer = RenderLayer.of((walls ? "phase_core_lines_walls_" : "phase_core_lines_") + half, VertexFormats.LINES,
                    VertexFormat.DrawMode.LINES, 1536, b.build(false));
            cache[half] = layer;
        }
        return layer;
    }

    /** A soft translucent fill of a box in the current frame of the stack (the hitbox fill). */
    public static void fillBox(VertexConsumerProvider consumers, MatrixStack m, Box b, int color) {
        box(consumers.getBuffer(QUADS), m.peek(), (float) b.minX, (float) b.minY, (float) b.minZ, (float) b.maxX, (float) b.maxY,
                (float) b.maxZ, color);
    }

    /** A flat ring in the XY plane; a moon is widest on one side and closes to nothing on the other. */
    static void ring(VertexConsumer v, MatrixStack.Entry entry, float r, float thick, boolean moon, int color) {
        for (int s = 0; s < SEGMENTS; s++) {
            float w0 = moon ? thick * (1f + COS[s]) : thick;
            float w1 = moon ? thick * (1f + COS[s + 1]) : thick;
            v.vertex(entry, COS[s] * (r - w0), SIN[s] * (r - w0), 0f).color(color);
            v.vertex(entry, COS[s] * r, SIN[s] * r, 0f).color(color);
            v.vertex(entry, COS[s + 1] * r, SIN[s + 1] * r, 0f).color(color);
            v.vertex(entry, COS[s + 1] * (r - w1), SIN[s + 1] * (r - w1), 0f).color(color);
        }
    }

    /** A quad in the XY plane from four corners, all of one colour. */
    static void quad(VertexConsumer v, MatrixStack.Entry entry, float x0, float y0, float x1, float y1, float x2, float y2,
                     float x3, float y3, int color) {
        v.vertex(entry, x0, y0, 0f).color(color);
        v.vertex(entry, x1, y1, 0f).color(color);
        v.vertex(entry, x2, y2, 0f).color(color);
        v.vertex(entry, x3, y3, 0f).color(color);
    }

    /** The six faces of a box, for soft fills. */
    static void box(VertexConsumer v, MatrixStack.Entry e, float x0, float y0, float z0, float x1, float y1, float z1, int c) {
        v.vertex(e, x0, y0, z0).color(c);
        v.vertex(e, x1, y0, z0).color(c);
        v.vertex(e, x1, y0, z1).color(c);
        v.vertex(e, x0, y0, z1).color(c);
        v.vertex(e, x0, y1, z0).color(c);
        v.vertex(e, x0, y1, z1).color(c);
        v.vertex(e, x1, y1, z1).color(c);
        v.vertex(e, x1, y1, z0).color(c);
        v.vertex(e, x0, y0, z0).color(c);
        v.vertex(e, x0, y1, z0).color(c);
        v.vertex(e, x1, y1, z0).color(c);
        v.vertex(e, x1, y0, z0).color(c);
        v.vertex(e, x0, y0, z1).color(c);
        v.vertex(e, x1, y0, z1).color(c);
        v.vertex(e, x1, y1, z1).color(c);
        v.vertex(e, x0, y1, z1).color(c);
        v.vertex(e, x0, y0, z0).color(c);
        v.vertex(e, x0, y0, z1).color(c);
        v.vertex(e, x0, y1, z1).color(c);
        v.vertex(e, x0, y1, z0).color(c);
        v.vertex(e, x1, y0, z0).color(c);
        v.vertex(e, x1, y1, z0).color(c);
        v.vertex(e, x1, y1, z1).color(c);
        v.vertex(e, x1, y0, z1).color(c);
    }
}
