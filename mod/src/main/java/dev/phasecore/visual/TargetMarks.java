package dev.phasecore.visual;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.phasecore.ui.core.Colors;

/**
 * Shapes of the target marks in the entity's own frame, light coming from the side like the moon's terminator: a
 * dim night side and a lit edge in the accent with a warm bone highlight where light meets shadow. No neon, no glow.
 */
final class TargetMarks {
    /** Segments of the lit arc of the orbit, out of {@link WorldLayers#SEGMENTS}. */
    private static final int ARC = 14;

    private TargetMarks() {
    }

    /** The edge colour: the accent warmed towards bone. */
    static int edge(int accent, float k) {
        return Colors.lerp(accent, Colors.MOONLIGHT, k);
    }

    /**
     * «Орбита»: a ring lying at the feet in the XY plane of the given entry (the caller turns it flat), with a lit arc
     * that sweeps around; the arc is brightest and widest at its leading edge, like the terminator crossing the moon.
     *
     * @param lead segment index where the lit arc ends (it moves with time)
     */
    static void orbit(VertexConsumer v, PoseStack.Pose e, float r, float thick, int lead, float alpha, int accent) {
        int base = Colors.withAlpha(accent, 0.32f * alpha);
        int n = WorldLayers.SEGMENTS;
        for (int s = 0; s < n; s++) {
            int ahead = Math.floorMod(lead - s, n);
            if (ahead < ARC) {
                continue;
            }
            float t0 = thick * 0.55f;
            WorldLayers.point(v, e, WorldLayers.COS[s] * (r - t0), WorldLayers.SIN[s] * (r - t0), 0f, base);
            WorldLayers.point(v, e, WorldLayers.COS[s] * r, WorldLayers.SIN[s] * r, 0f, base);
            WorldLayers.point(v, e, WorldLayers.COS[s + 1] * r, WorldLayers.SIN[s + 1] * r, 0f, base);
            WorldLayers.point(v, e, WorldLayers.COS[s + 1] * (r - t0), WorldLayers.SIN[s + 1] * (r - t0), 0f, base);
        }
        for (int k = 0; k < ARC; k++) {
            int s = Math.floorMod(lead - ARC + 1 + k, n);
            float u0 = k / (float) ARC;
            float u1 = (k + 1) / (float) ARC;
            float w0 = thick * (0.55f + 0.75f * u0 * u0);
            float w1 = thick * (0.55f + 0.75f * u1 * u1);
            int c0 = Colors.withAlpha(edge(accent, 0.35f * u0 * u0), alpha * (0.2f + 0.8f * u0 * u0));
            int c1 = Colors.withAlpha(edge(accent, 0.35f * u1 * u1), alpha * (0.2f + 0.8f * u1 * u1));
            WorldLayers.point(v, e, WorldLayers.COS[s] * (r - w0), WorldLayers.SIN[s] * (r - w0), 0f, c0);
            WorldLayers.point(v, e, WorldLayers.COS[s] * r, WorldLayers.SIN[s] * r, 0f, c0);
            WorldLayers.point(v, e, WorldLayers.COS[s + 1] * r, WorldLayers.SIN[s + 1] * r, 0f, c1);
            WorldLayers.point(v, e, WorldLayers.COS[s + 1] * (r - w1), WorldLayers.SIN[s + 1] * (r - w1), 0f, c1);
        }
        // the terminator itself: a short bright stroke across the ring at the head of the arc
        int s = Math.floorMod(lead + 1, n);
        float cx = WorldLayers.COS[s];
        float cy = WorldLayers.SIN[s];
        float tx = -cy * thick * 0.35f;
        float ty = cx * thick * 0.35f;
        float in = r - thick * 1.6f;
        float out = r + thick * 0.45f;
        int hot = Colors.withAlpha(edge(accent, 0.6f), alpha);
        WorldLayers.quad(v, e, cx * in - tx, cy * in - ty, cx * out - tx, cy * out - ty, cx * out + tx, cy * out + ty,
                cx * in + tx, cy * in + ty, hot);
    }

    /**
     * «Серп»: a thin crescent standing around the body, facing the camera, widest on its lit side with a warm edge
     * along the outside of that side.
     */
    static void crescent(VertexConsumer v, PoseStack.Pose e, float r, float thick, float alpha, int accent) {
        WorldLayers.ring(v, e, r, thick, true, Colors.withAlpha(accent, 0.75f * alpha));
        int rim = Colors.withAlpha(edge(accent, 0.55f), alpha);
        float w = thick * 0.28f;
        for (int s = 0; s < WorldLayers.SEGMENTS; s++) {
            float c0 = WorldLayers.COS[s];
            float c1 = WorldLayers.COS[s + 1];
            if (c0 < 0.05f && c1 < 0.05f) {
                continue;
            }
            float r0 = r + w * Math.max(0f, c0);
            float r1 = r + w * Math.max(0f, c1);
            WorldLayers.point(v, e, c0 * r, WorldLayers.SIN[s] * r, 0f, rim);
            WorldLayers.point(v, e, c0 * r0, WorldLayers.SIN[s] * r0, 0f, rim);
            WorldLayers.point(v, e, c1 * r1, WorldLayers.SIN[s + 1] * r1, 0f, rim);
            WorldLayers.point(v, e, c1 * r, WorldLayers.SIN[s + 1] * r, 0f, rim);
        }
    }

    /**
     * «Метка»: a small diamond facing the camera, split by a bent terminator into a dim night half and a lit half with a
     * warm edge.
     */
    static void diamond(VertexConsumer v, PoseStack.Pose e, float s, float alpha, int accent) {
        float h = s * 1.4f;
        float bend = -s * 0.28f;
        int night = Colors.withAlpha(Colors.lerp(accent, Colors.NIGHT, 0.55f), 0.55f * alpha);
        int lit = Colors.withAlpha(accent, 0.95f * alpha);
        int rim = Colors.withAlpha(edge(accent, 0.6f), alpha);
        WorldLayers.quad(v, e, 0f, h, -s, 0f, 0f, -h, bend, 0f, night);
        WorldLayers.quad(v, e, 0f, h, bend, 0f, 0f, -h, s, 0f, lit);
        float w = s * 0.16f;
        WorldLayers.quad(v, e, 0f, h, s, 0f, s + w, 0f, 0f, h + w * 1.4f, rim);
        WorldLayers.quad(v, e, s, 0f, 0f, -h, 0f, -h - w * 1.4f, s + w, 0f, rim);
    }

    /** The friend's mark: a small crescent moon facing the camera, in the friend's colour. */
    static void moon(VertexConsumer v, PoseStack.Pose e, float r, float alpha, int color) {
        WorldLayers.ring(v, e, r, r * 0.34f, true, Colors.withAlpha(color, 0.9f * alpha));
    }

    /**
     * «Скобки»: three short strokes at every corner of the box. Thin bars and not lines: shader packs draw lines one
     * pixel wide, whatever width is asked for, and the mark would be gone.
     */
    static void brackets(VertexConsumer v, PoseStack.Pose e, float x0, float y0, float z0, float x1, float y1, float z1,
                         float len, float w, int color) {
        float lx = Math.min(len, (x1 - x0) * 0.4f);
        float ly = Math.min(len, (y1 - y0) * 0.4f);
        float lz = Math.min(len, (z1 - z0) * 0.4f);
        for (int i = 0; i < 8; i++) {
            float x = (i & 1) == 0 ? x0 : x1;
            float y = (i & 2) == 0 ? y0 : y1;
            float z = (i & 4) == 0 ? z0 : z1;
            float sx = (i & 1) == 0 ? 1f : -1f;
            float sy = (i & 2) == 0 ? 1f : -1f;
            float sz = (i & 4) == 0 ? 1f : -1f;
            // The first bar owns the corner itself, the other two start beside it: translucent bars must not overlap.
            WorldLayers.box(v, e, x - sx * w, y - w, z - w, x + sx * lx, y + w, z + w, color);
            WorldLayers.box(v, e, x - w, y + sy * w, z - w, x + w, y + sy * ly, z + w, color);
            WorldLayers.box(v, e, x - w, y - w, z + sz * w, x + w, y + w, z + sz * lz, color);
        }
    }
}
