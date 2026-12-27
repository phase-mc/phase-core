package dev.phasecore.visual;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.phasecore.compat.LayerTypes;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.phys.AABB;


/**
 * Layers for Phase marks in the world. All of them test depth, so nothing is seen through walls; the only exception is
 * the "through walls" option of the target mark, and that one exists only where the server rules allow it.
 */
public final class WorldLayers {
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

    /** Flat translucent quads, pulled slightly towards the camera so they do not fight with the surface below. */
    static final RenderType QUADS = LayerTypes.QUADS;

    /**
     * Only the depth of the same quads, drawn right after them under a shader pack. Packs lay clouds and distance fog over
     * the picture later and take the distance from the depth, so without it they cover the shape as if it were as far as
     * whatever is behind it.
     */
    static final RenderType QUADS_DEPTH = LayerTypes.QUADS_DEPTH;

    /** The same quads without the depth test: the target mark through walls, where allowed. */
    static final RenderType QUADS_WALLS = LayerTypes.QUADS_WALLS;

    /**
     * Solid shapes (the mascot): they write depth, so the near side of a round body always covers its far side, and
     * they test it like the rest of the world. No culling, so the winding of the faces does not matter.
     */
    static final RenderType SOLID = LayerTypes.SOLID;

    private WorldLayers() {
    }

    /** The game's own line layer with a chosen width in physical pixels, rounded to halves. */
    public static RenderType lines(float pixels) {
        return LayerTypes.lines(pixels);
    }

    /** One segment of a line layer made with {@link #lines} for the same width; {@code dx, dy, dz} is its direction of length one. */
    static void line(VertexConsumer v, PoseStack.Pose e, float x0, float y0, float z0, float x1, float y1, float z1, float dx, float dy,
                     float dz, float pixels, int color) {
        LayerTypes.lineVertex(v, e, x0, y0, z0, dx, dy, dz, pixels, color);
        LayerTypes.lineVertex(v, e, x1, y1, z1, dx, dy, dz, pixels, color);
    }

    /** A soft translucent fill of a box in the current frame of the stack (the hitbox fill). */
    public static void fillBox(MultiBufferSource consumers, PoseStack m, AABB b, int color) {
        box(consumers.getBuffer(QUADS), m.last(), (float) b.minX, (float) b.minY, (float) b.minZ, (float) b.maxX, (float) b.maxY,
                (float) b.maxZ, color);
    }

    /** A flat ring in the XY plane; a moon is widest on one side and closes to nothing on the other. */
    static void ring(VertexConsumer v, PoseStack.Pose entry, float r, float thick, boolean moon, int color) {
        for (int s = 0; s < SEGMENTS; s++) {
            float w0 = moon ? thick * (1f + COS[s]) : thick;
            float w1 = moon ? thick * (1f + COS[s + 1]) : thick;
            v.addVertex(entry, COS[s] * (r - w0), SIN[s] * (r - w0), 0f).setColor(color);
            v.addVertex(entry, COS[s] * r, SIN[s] * r, 0f).setColor(color);
            v.addVertex(entry, COS[s + 1] * r, SIN[s + 1] * r, 0f).setColor(color);
            v.addVertex(entry, COS[s + 1] * (r - w1), SIN[s + 1] * (r - w1), 0f).setColor(color);
        }
    }

    /** A quad in the XY plane from four corners, all of one colour. */
    static void quad(VertexConsumer v, PoseStack.Pose entry, float x0, float y0, float x1, float y1, float x2, float y2,
                     float x3, float y3, int color) {
        v.addVertex(entry, x0, y0, 0f).setColor(color);
        v.addVertex(entry, x1, y1, 0f).setColor(color);
        v.addVertex(entry, x2, y2, 0f).setColor(color);
        v.addVertex(entry, x3, y3, 0f).setColor(color);
    }

    /** The six faces of a box, for soft fills. */
    static void box(VertexConsumer v, PoseStack.Pose e, float x0, float y0, float z0, float x1, float y1, float z1, int c) {
        v.addVertex(e, x0, y0, z0).setColor(c);
        v.addVertex(e, x1, y0, z0).setColor(c);
        v.addVertex(e, x1, y0, z1).setColor(c);
        v.addVertex(e, x0, y0, z1).setColor(c);
        v.addVertex(e, x0, y1, z0).setColor(c);
        v.addVertex(e, x0, y1, z1).setColor(c);
        v.addVertex(e, x1, y1, z1).setColor(c);
        v.addVertex(e, x1, y1, z0).setColor(c);
        v.addVertex(e, x0, y0, z0).setColor(c);
        v.addVertex(e, x0, y1, z0).setColor(c);
        v.addVertex(e, x1, y1, z0).setColor(c);
        v.addVertex(e, x1, y0, z0).setColor(c);
        v.addVertex(e, x0, y0, z1).setColor(c);
        v.addVertex(e, x1, y0, z1).setColor(c);
        v.addVertex(e, x1, y1, z1).setColor(c);
        v.addVertex(e, x0, y1, z1).setColor(c);
        v.addVertex(e, x0, y0, z0).setColor(c);
        v.addVertex(e, x0, y0, z1).setColor(c);
        v.addVertex(e, x0, y1, z1).setColor(c);
        v.addVertex(e, x0, y1, z0).setColor(c);
        v.addVertex(e, x1, y0, z0).setColor(c);
        v.addVertex(e, x1, y1, z0).setColor(c);
        v.addVertex(e, x1, y1, z1).setColor(c);
        v.addVertex(e, x1, y0, z1).setColor(c);
    }
}
