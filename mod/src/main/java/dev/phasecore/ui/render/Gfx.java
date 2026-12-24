package dev.phasecore.ui.render;

import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.core.ThemeAccent;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import org.joml.Matrix4f;

/**
 * The Phase drawing layer on top of {@link DrawContext}: float coordinates, anti-aliased rounded shapes,
 * gradients and soft glows, all emitted into the GUI layer. Edges are feathered by one physical pixel,
 * so panels stay smooth at any GUI scale. Shapes and vanilla text are flushed in painter's order.
 */
public final class Gfx {
    private static final Gfx INSTANCE = new Gfx();
    private static final int MAX_OUTLINE = 4 * 16 + 8;
    private static final float[] CORNER_START = {(float) Math.PI, (float) (Math.PI * 1.5), 0f, (float) (Math.PI * 0.5)};

    private DrawContext ctx;
    private float pxPerUnit = 2f;
    private final float[] alphaStack = new float[16];
    private int alphaDepth;
    private float alpha = 1f;
    private boolean pendingShapes;
    private boolean pendingOther;

    private final float[] ox = new float[MAX_OUTLINE];
    private final float[] oy = new float[MAX_OUTLINE];
    private final float[] nx = new float[MAX_OUTLINE];
    private final float[] ny = new float[MAX_OUTLINE];
    private int outlineCount;
    private final float[] orbitPx = new float[3];
    private final float[] orbitPy = new float[3];
    private final float[] orbitQx = new float[3];
    private final float[] orbitQy = new float[3];
    private final float[] moonX = new float[MoonPhase.MAX_POINTS];
    private final float[] moonA = new float[MoonPhase.MAX_POINTS];

    private Gfx() {
    }

    /**
     * Starts drawing for a frame.
     * @param pxPerUnit physical pixels per drawing unit (used for feathering and crisp text)
     */
    public static Gfx begin(DrawContext context, float pxPerUnit) {
        Gfx g = INSTANCE;
        g.ctx = context;
        g.pxPerUnit = Math.max(0.5f, pxPerUnit);
        g.alphaDepth = 0;
        g.alpha = 1f;
        g.pendingShapes = false;
        g.pendingOther = false;
        return g;
    }

    public DrawContext ctx() {
        return ctx;
    }

    public float pxPerUnit() {
        return pxPerUnit;
    }

    public void setPxPerUnit(float value) {
        pxPerUnit = Math.max(0.5f, value);
    }

    /** One physical pixel in drawing units. */
    public float px() {
        return 1f / pxPerUnit;
    }

    /** Snaps a coordinate to the physical pixel grid. */
    public float snap(float v) {
        return Math.round(v * pxPerUnit) / pxPerUnit;
    }

    public void pushAlpha(float k) {
        if (alphaDepth < alphaStack.length) {
            alphaStack[alphaDepth++] = alpha;
        }
        alpha *= Math.max(0f, Math.min(1f, k));
    }

    public void popAlpha() {
        if (alphaDepth > 0) {
            alpha = alphaStack[--alphaDepth];
        }
    }

    public float alpha() {
        return alpha;
    }

    public int tint(int argb) {
        return Colors.fade(argb, alpha);
    }

    // ---- ordering -------------------------------------------------------------------------------

    /** Draws everything queued so far. Call before vanilla draws that render immediately. */
    public void flush() {
        if (pendingShapes || pendingOther) {
            ctx.draw();
        }
        pendingShapes = false;
        pendingOther = false;
    }

    /** Text, items and textures go through other layers; keep them ordered with shapes. */
    public void beforeOther() {
        if (pendingShapes) {
            ctx.draw();
            pendingShapes = false;
        }
        pendingOther = true;
    }

    private VertexConsumer shapes() {
        if (pendingOther) {
            ctx.draw();
            pendingOther = false;
        }
        pendingShapes = true;
        return ctx.getVertexConsumers().getBuffer(RenderLayer.getGui());
    }

    // ---- primitives -----------------------------------------------------------------------------

    private void vtx(VertexConsumer vc, Matrix4f m, float x, float y, int c) {
        vc.vertex(m, x, y, 0f).color(c);
    }

    /** Triangle as a degenerate quad, wound to face the GUI camera. */
    private void tri(VertexConsumer vc, Matrix4f m, float ax, float ay, int ac, float bx, float by, int bc,
                     float cx, float cy, int cc) {
        float cross = (bx - ax) * (cy - ay) - (cx - ax) * (by - ay);
        if (cross > 0f) {
            vtx(vc, m, ax, ay, ac);
            vtx(vc, m, cx, cy, cc);
            vtx(vc, m, bx, by, bc);
            vtx(vc, m, bx, by, bc);
        } else {
            vtx(vc, m, ax, ay, ac);
            vtx(vc, m, bx, by, bc);
            vtx(vc, m, cx, cy, cc);
            vtx(vc, m, cx, cy, cc);
        }
    }

    /** Quad a-b-c-d (any winding, convex). */
    private void quad(VertexConsumer vc, Matrix4f m, float ax, float ay, int ac, float bx, float by, int bc,
                      float cx, float cy, int cc, float dx, float dy, int dc) {
        float area = (ax * by - bx * ay) + (bx * cy - cx * by) + (cx * dy - dx * cy) + (dx * ay - ax * dy);
        if (area > 0f) {
            vtx(vc, m, dx, dy, dc);
            vtx(vc, m, cx, cy, cc);
            vtx(vc, m, bx, by, bc);
            vtx(vc, m, ax, ay, ac);
        } else {
            vtx(vc, m, ax, ay, ac);
            vtx(vc, m, bx, by, bc);
            vtx(vc, m, cx, cy, cc);
            vtx(vc, m, dx, dy, dc);
        }
    }

    private Matrix4f matrix() {
        return ctx.getMatrices().peek().getPositionMatrix();
    }

    public void rect(float x, float y, float w, float h, int color) {
        if (w <= 0 || h <= 0) {
            return;
        }
        int c = tint(color);
        if (Colors.alpha(c) == 0) {
            return;
        }
        VertexConsumer vc = shapes();
        quad(vc, matrix(), x, y, c, x + w, y, c, x + w, y + h, c, x, y + h, c);
    }

    public void gradientV(float x, float y, float w, float h, int top, int bottom) {
        if (w <= 0 || h <= 0) {
            return;
        }
        int t = tint(top);
        int b = tint(bottom);
        VertexConsumer vc = shapes();
        quad(vc, matrix(), x, y, t, x + w, y, t, x + w, y + h, b, x, y + h, b);
    }

    public void gradientH(float x, float y, float w, float h, int left, int right) {
        if (w <= 0 || h <= 0) {
            return;
        }
        int l = tint(left);
        int r = tint(right);
        VertexConsumer vc = shapes();
        quad(vc, matrix(), x, y, l, x + w, y, r, x + w, y + h, r, x, y + h, l);
    }

    /** Hairline aligned to the pixel grid. */
    public void hline(float x, float y, float w, int color) {
        rect(snap(x), snap(y), w, px(), color);
    }

    public void vline(float x, float y, float h, int color) {
        rect(snap(x), snap(y), px(), h, color);
    }

    // ---- rounded shapes -------------------------------------------------------------------------

    private int cornerSegments(float r) {
        float pixels = r * pxPerUnit;
        return Math.max(2, Math.min(16, (int) Math.ceil(pixels / 1.6f) + 1));
    }

    /** Builds the outline of a rounded rect, clockwise from the top-left arc, with outward normals. */
    private void outline(float x, float y, float w, float h, float r) {
        r = Math.max(0f, Math.min(r, Math.min(w, h) / 2f));
        int seg = r > 0.01f ? cornerSegments(r) : 1;
        outlineCount = 0;
        // corner centers: TL, TR, BR, BL; start angles in screen space (y down)
        for (int c = 0; c < 4; c++) {
            float cx = c == 0 || c == 3 ? x + r : x + w - r;
            float cy = c < 2 ? y + r : y + h - r;
            float start = CORNER_START[c];
            for (int i = 0; i <= seg; i++) {
                float a = start + (float) (Math.PI * 0.5) * i / seg;
                float cos = (float) Math.cos(a);
                float sin = (float) Math.sin(a);
                if (r <= 0.01f) {
                    // sharp corner: diagonal normal
                    cos = c == 0 || c == 3 ? -0.7071f : 0.7071f;
                    sin = c == 0 || c == 1 ? -0.7071f : 0.7071f;
                    ox[outlineCount] = cx;
                    oy[outlineCount] = cy;
                    nx[outlineCount] = cos * 1.4142f;
                    ny[outlineCount] = sin * 1.4142f;
                    outlineCount++;
                    break;
                }
                ox[outlineCount] = cx + cos * r;
                oy[outlineCount] = cy + sin * r;
                nx[outlineCount] = cos;
                ny[outlineCount] = sin;
                outlineCount++;
            }
        }
    }

    public void round(float x, float y, float w, float h, float r, int color) {
        roundGradient(x, y, w, h, r, color, color);
    }

    /** Filled rounded rect with a vertical gradient and a one-pixel feathered edge. */
    public void roundGradient(float x, float y, float w, float h, float r, int top, int bottom) {
        if (w <= 0 || h <= 0) {
            return;
        }
        int t = tint(top);
        int b = tint(bottom);
        if (Colors.alpha(t) == 0 && Colors.alpha(b) == 0) {
            return;
        }
        float f = px();
        float half = f * 0.5f;
        outline(x, y, w, h, r);
        VertexConsumer vc = shapes();
        Matrix4f m = matrix();
        float mx = x + w / 2f;
        float my = y + h / 2f;
        int mc = Colors.lerp(t, b, 0.5f);
        int n = outlineCount;
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            float ax = ox[i] - nx[i] * half, ay = oy[i] - ny[i] * half;
            float bx = ox[j] - nx[j] * half, by = oy[j] - ny[j] * half;
            int ac = Colors.lerp(t, b, (ay - y) / h);
            int bc = Colors.lerp(t, b, (by - y) / h);
            tri(vc, m, mx, my, mc, ax, ay, ac, bx, by, bc);
            // feather ring
            float aox = ox[i] + nx[i] * half, aoy = oy[i] + ny[i] * half;
            float box = ox[j] + nx[j] * half, boy = oy[j] + ny[j] * half;
            quad(vc, m, ax, ay, ac, bx, by, bc, box, boy, bc & 0x00FFFFFF, aox, aoy, ac & 0x00FFFFFF);
        }
    }

    /** Rounded outline of the given thickness, drawn inside the rect bounds. */
    public void stroke(float x, float y, float w, float h, float r, float thickness, int color) {
        if (w <= 0 || h <= 0) {
            return;
        }
        int c = tint(color);
        if (Colors.alpha(c) == 0) {
            return;
        }
        float t = Math.max(thickness, px());
        boolean feather = t * pxPerUnit >= 1.5f;
        float sx = feather ? x : snap(x);
        float sy = feather ? y : snap(y);
        float sw = feather ? w : Math.max(px(), snap(x + w) - sx);
        float sh = feather ? h : Math.max(px(), snap(y + h) - sy);
        outline(sx, sy, sw, sh, r);
        VertexConsumer vc = shapes();
        Matrix4f m = matrix();
        int n = outlineCount;
        float half = feather ? px() * 0.5f : 0f;
        int clear = c & 0x00FFFFFF;
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            float aox = ox[i] - nx[i] * half, aoy = oy[i] - ny[i] * half;
            float box = ox[j] - nx[j] * half, boy = oy[j] - ny[j] * half;
            float aix = ox[i] - nx[i] * (t - half), aiy = oy[i] - ny[i] * (t - half);
            float bix = ox[j] - nx[j] * (t - half), biy = oy[j] - ny[j] * (t - half);
            quad(vc, m, aox, aoy, c, box, boy, c, bix, biy, c, aix, aiy, c);
            if (feather) {
                float f = px();
                quad(vc, m, aox, aoy, c, box, boy, c, box + nx[j] * f, boy + ny[j] * f, clear, aox + nx[i] * f, aoy + ny[i] * f, clear);
                quad(vc, m, aix, aiy, c, bix, biy, c, bix - nx[j] * f, biy - ny[j] * f, clear, aix - nx[i] * f, aiy - ny[i] * f, clear);
            }
        }
    }

    /**
     * Soft shadow of the panel {@code x, y, w, h}, fading out over {@code size} units; drawn before the panel itself.
     * Its body is the panel moved in by {@code inset} on the left and right, with its top lowered by {@code top} and its
     * bottom by {@code bottom}. The part of the body that shows under the panel's lower edge is filled; nothing is
     * filled behind the panel, so a see-through one keeps its look.
     */
    public void shadow(float x, float y, float w, float h, float r, float inset, float top, float bottom, float size, int color) {
        int c = tint(color);
        if (Colors.alpha(c) == 0 || size <= 0) {
            return;
        }
        outline(x + inset, y + top, w - inset * 2f, h - top + bottom, r);
        VertexConsumer vc = shapes();
        Matrix4f m = matrix();
        int clear = c & 0x00FFFFFF;
        int n = outlineCount;
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            quad(vc, m, ox[i], oy[i], c, ox[j], oy[j], c, ox[j] + nx[j] * size, oy[j] + ny[j] * size, clear,
                    ox[i] + nx[i] * size, oy[i] + ny[i] * size, clear);
        }
        // the second half of the outline is its bottom, from right to left: without this fill a lighter strip would
        // stay between the panel and its lowered shadow
        for (int i = n / 2; i < n - 1; i++) {
            float ya = Math.min(oy[i], bottomEdge(ox[i], x, y, w, h, r));
            float yb = Math.min(oy[i + 1], bottomEdge(ox[i + 1], x, y, w, h, r));
            if (oy[i] > ya || oy[i + 1] > yb) {
                quad(vc, m, ox[i], ya, c, ox[i + 1], yb, c, ox[i + 1], oy[i + 1], c, ox[i], oy[i], c);
            }
        }
    }

    /** Height of the lower edge of a rounded rect at {@code px}, following its corners. */
    static float bottomEdge(float px, float x, float y, float w, float h, float r) {
        float k = Math.max(0f, Math.min(r, Math.min(w, h) / 2f));
        float into = Math.min(k, Math.max(0f, Math.max(x + k - px, px - (x + w - k))));
        return y + h - k + (float) Math.sqrt(k * k - into * into);
    }

    /**
     * Panel: fill, a hairline edge and the {@link #rim} of light on its lit (right) side and top.
     */
    public void panel(float x, float y, float w, float h, float r, int fill, int edge) {
        float sx = snap(x);
        float sy = snap(y);
        float sw = Math.max(px(), snap(x + w) - sx);
        float sh = Math.max(px(), snap(y + h) - sy);
        round(sx, sy, sw, sh, r, fill);
        stroke(sx, sy, sw, sh, r, px(), edge);
        rim(sx, sy, sw, sh, r, ThemeAccent.current());
    }

    /** Share of the accent in the side line of the rim. */
    public static final float RIM_SIDE = 0.38f;
    /** Share of bone in the top line of the rim. */
    public static final float RIM_TOP = 0.06f;

    /**
     * Rim of light: a one-pixel line in the accent at 38 % along the right side and a bone line at 6 % along the
     * top, inside the bounds, as if lit from the right. Takes the place of a frame around panels and cards.
     */
    public void rim(float x, float y, float w, float h, float r, int accent) {
        float sx = snap(x);
        float sy = snap(y);
        float sw = Math.max(px(), snap(x + w) - sx);
        float sh = Math.max(px(), snap(y + h) - sy);
        float inset = Math.min(Math.max(r, px()), Math.min(sw, sh) / 2f);
        int top = Colors.withAlpha(Colors.BONE, RIM_TOP);
        if (sw > inset * 2f) {
            rect(sx + inset, sy, sw - inset * 2f, px(), top);
        }
        int side = Colors.withAlpha(accent, RIM_SIDE);
        if (sh > inset * 2f) {
            rect(sx + sw - px(), sy + inset, px(), sh - inset * 2f, side);
        }
        if (inset > px()) {
            // the side line follows the rounded corners and fades out towards the top and the bottom
            float c = sx + sw - inset;
            int corner = Colors.withAlpha(accent, RIM_SIDE * 0.7f);
            arc(c, sy + inset, inset - px() * 0.5f, (float) (-Math.PI / 4), 0f, px(), corner);
            arc(c, sy + sh - inset, inset - px() * 0.5f, 0f, (float) (Math.PI / 4), px(), corner);
        }
    }

    /** Share of the glass opacity that the dark fill takes; the rest is the world behind it. */
    public static final float GLASS = 0.86f;

    /**
     * Glass over the live world, without blur: a dark fill, a hairline edge and light along the top.
     *
     * @param opacity 0..1, as in the HUD settings
     */
    public void glass(float x, float y, float w, float h, float r, float opacity) {
        round(x, y, w, h, r, Colors.withAlpha(Colors.GLASS, opacity * GLASS));
        stroke(x, y, w, h, r, px(), Colors.fade(Colors.LINE, Math.min(1f, opacity + 0.2f)));
        float inset = Math.max(r, 2f);
        if (w > inset * 2f) {
            float half = w / 2f - inset;
            int top = Colors.fade(Colors.withAlpha(Colors.BONE, RIM_TOP), Math.min(1f, opacity + 0.2f));
            float ly = snap(y) + px();
            gradientH(x + inset, ly, half, px(), top & 0x00FFFFFF, top);
            gradientH(x + inset + half, ly, half, px(), top, top & 0x00FFFFFF);
        }
    }

    // ---- circles and glows ----------------------------------------------------------------------

    private int circleSegments(float r) {
        return Math.max(12, Math.min(96, (int) (r * pxPerUnit * 0.9f) + 8));
    }

    public void circle(float cx, float cy, float r, int color) {
        ellipse(cx, cy, r, r, color, color);
    }

    /** Filled ellipse, center colour to edge colour, with a feathered rim. */
    public void ellipse(float cx, float cy, float rx, float ry, int center, int edge) {
        int ci = tint(center);
        int ce = tint(edge);
        if (Colors.alpha(ci) == 0 && Colors.alpha(ce) == 0) {
            return;
        }
        VertexConsumer vc = shapes();
        Matrix4f m = matrix();
        int seg = circleSegments(Math.max(rx, ry));
        float f = px() * 0.5f;
        float prevX = cx + rx - f, prevY = cy;
        for (int i = 1; i <= seg; i++) {
            float a = (float) (Math.PI * 2 * i / seg);
            float cos = (float) Math.cos(a), sin = (float) Math.sin(a);
            float x = cx + cos * (rx - f), y = cy + sin * (ry - f);
            tri(vc, m, cx, cy, ci, prevX, prevY, ce, x, y, ce);
            float pa = (float) (Math.PI * 2 * (i - 1) / seg);
            float pcos = (float) Math.cos(pa), psin = (float) Math.sin(pa);
            quad(vc, m, prevX, prevY, ce, x, y, ce, cx + cos * (rx + f), cy + sin * (ry + f), ce & 0x00FFFFFF,
                    cx + pcos * (rx + f), cy + psin * (ry + f), ce & 0x00FFFFFF);
            prevX = x;
            prevY = y;
        }
    }

    /**
     * A thin, anti-aliased orbit: a tilted ellipse outline whose brightness follows a light direction
     * ({@code light} radians in the ellipse's own frame), so it reads as lit from one side.
     */
    public void orbit(float cx, float cy, float rx, float ry, float rotation, float thickness, int color, float light) {
        int c = tint(color);
        if (Colors.alpha(c) == 0 || rx <= 0 || ry <= 0) {
            return;
        }
        VertexConsumer vc = shapes();
        Matrix4f m = matrix();
        int seg = 160;
        float hw = Math.max(thickness, px()) / 2f + px() * 0.5f;
        float cr = (float) Math.cos(rotation), sr = (float) Math.sin(rotation);
        float[] px = orbitPx, py = orbitPy, qx = orbitQx, qy = orbitQy;
        int prev = 0;
        for (int i = 0; i <= seg; i++) {
            float a = (float) (Math.PI * 2 * i / seg);
            float cos = (float) Math.cos(a), sin = (float) Math.sin(a);
            float ex = rx * cos, ey = ry * sin;
            float nx = ry * cos, ny = rx * sin;
            float nl = (float) Math.sqrt(nx * nx + ny * ny);
            nx /= nl;
            ny /= nl;
            float k = 0.25f + 0.75f * (0.5f + 0.5f * (float) Math.cos(a - light));
            int ci = Colors.fade(c, k);
            for (int j = 0; j < 3; j++) {
                float off = (j - 1) * hw;
                float lx = ex + nx * off, ly = ey + ny * off;
                qx[j] = cx + lx * cr - ly * sr;
                qy[j] = cy + lx * sr + ly * cr;
            }
            if (i > 0) {
                int clearPrev = prev & 0x00FFFFFF;
                int clear = ci & 0x00FFFFFF;
                quad(vc, m, px[0], py[0], clearPrev, qx[0], qy[0], clear, qx[1], qy[1], ci, px[1], py[1], prev);
                quad(vc, m, px[1], py[1], prev, qx[1], qy[1], ci, qx[2], qy[2], clear, px[2], py[2], clearPrev);
            }
            System.arraycopy(qx, 0, px, 0, 3);
            System.arraycopy(qy, 0, py, 0, 3);
            prev = ci;
        }
    }

    /** Radial glow: colour at the center fading to transparent at the radii (no hard edge). */
    public void glow(float cx, float cy, float rx, float ry, int color) {
        int c = tint(color);
        if (Colors.alpha(c) == 0) {
            return;
        }
        VertexConsumer vc = shapes();
        Matrix4f m = matrix();
        int seg = 48;
        int mid = Colors.fade(c, 0.42f);
        int clear = c & 0x00FFFFFF;
        for (int i = 0; i < seg; i++) {
            float a0 = (float) (Math.PI * 2 * i / seg);
            float a1 = (float) (Math.PI * 2 * (i + 1) / seg);
            float c0 = (float) Math.cos(a0), s0 = (float) Math.sin(a0);
            float c1 = (float) Math.cos(a1), s1 = (float) Math.sin(a1);
            // inner disc to 40% radius, then two rings for a smooth falloff
            tri(vc, m, cx, cy, c, cx + c0 * rx * 0.4f, cy + s0 * ry * 0.4f, Colors.fade(c, 0.78f),
                    cx + c1 * rx * 0.4f, cy + s1 * ry * 0.4f, Colors.fade(c, 0.78f));
            quad(vc, m, cx + c0 * rx * 0.4f, cy + s0 * ry * 0.4f, Colors.fade(c, 0.78f),
                    cx + c1 * rx * 0.4f, cy + s1 * ry * 0.4f, Colors.fade(c, 0.78f),
                    cx + c1 * rx * 0.7f, cy + s1 * ry * 0.7f, mid, cx + c0 * rx * 0.7f, cy + s0 * ry * 0.7f, mid);
            quad(vc, m, cx + c0 * rx * 0.7f, cy + s0 * ry * 0.7f, mid, cx + c1 * rx * 0.7f, cy + s1 * ry * 0.7f, mid,
                    cx + c1 * rx, cy + s1 * ry, clear, cx + c0 * rx, cy + s0 * ry, clear);
        }
    }

    /** Ring of a given thickness. */
    public void ring(float cx, float cy, float r, float thickness, int color) {
        arc(cx, cy, r - thickness / 2f, 0f, (float) (Math.PI * 2), thickness, color);
    }

    /** Stroked arc between two angles (radians, screen space, 0 = right, clockwise). */
    public void arc(float cx, float cy, float r, float a0, float a1, float thickness, int color) {
        int c = tint(color);
        if (Colors.alpha(c) == 0) {
            return;
        }
        VertexConsumer vc = shapes();
        Matrix4f m = matrix();
        int seg = Math.max(6, (int) (circleSegments(r) * Math.abs(a1 - a0) / (Math.PI * 2)));
        float f = px() * 0.5f;
        float ri = r - thickness / 2f, ro = r + thickness / 2f;
        int clear = c & 0x00FFFFFF;
        for (int i = 0; i < seg; i++) {
            float t0 = a0 + (a1 - a0) * i / seg;
            float t1 = a0 + (a1 - a0) * (i + 1) / seg;
            float c0 = (float) Math.cos(t0), s0 = (float) Math.sin(t0);
            float c1 = (float) Math.cos(t1), s1 = (float) Math.sin(t1);
            quad(vc, m, cx + c0 * (ri + f), cy + s0 * (ri + f), c, cx + c1 * (ri + f), cy + s1 * (ri + f), c,
                    cx + c1 * (ro - f), cy + s1 * (ro - f), c, cx + c0 * (ro - f), cy + s0 * (ro - f), c);
            quad(vc, m, cx + c0 * (ro - f), cy + s0 * (ro - f), c, cx + c1 * (ro - f), cy + s1 * (ro - f), c,
                    cx + c1 * (ro + f), cy + s1 * (ro + f), clear, cx + c0 * (ro + f), cy + s0 * (ro + f), clear);
            quad(vc, m, cx + c0 * (ri + f), cy + s0 * (ri + f), c, cx + c1 * (ri + f), cy + s1 * (ri + f), c,
                    cx + c1 * (ri - f), cy + s1 * (ri - f), clear, cx + c0 * (ri - f), cy + s0 * (ri - f), clear);
        }
    }

    /** Anti-aliased line segment with round caps. */
    public void line(float x1, float y1, float x2, float y2, float thickness, int color) {
        int c = tint(color);
        if (Colors.alpha(c) == 0) {
            return;
        }
        float dx = x2 - x1, dy = y2 - y1;
        float len = (float) Math.sqrt(dx * dx + dy * dy);
        if (len < 1e-4f) {
            circle(x1, y1, thickness / 2f, color);
            return;
        }
        float ux = dx / len, uy = dy / len;
        float hw = thickness / 2f;
        float f = px() * 0.5f;
        float pxn = -uy, pyn = ux;
        VertexConsumer vc = shapes();
        Matrix4f m = matrix();
        int clear = c & 0x00FFFFFF;
        float in = Math.max(0f, hw - f), out = hw + f;
        quad(vc, m, x1 + pxn * in, y1 + pyn * in, c, x2 + pxn * in, y2 + pyn * in, c,
                x2 - pxn * in, y2 - pyn * in, c, x1 - pxn * in, y1 - pyn * in, c);
        quad(vc, m, x1 + pxn * in, y1 + pyn * in, c, x2 + pxn * in, y2 + pyn * in, c,
                x2 + pxn * out, y2 + pyn * out, clear, x1 + pxn * out, y1 + pyn * out, clear);
        quad(vc, m, x1 - pxn * in, y1 - pyn * in, c, x2 - pxn * in, y2 - pyn * in, c,
                x2 - pxn * out, y2 - pyn * out, clear, x1 - pxn * out, y1 - pyn * out, clear);
        cap(vc, m, x1, y1, -ux, -uy, in, out, c, clear);
        cap(vc, m, x2, y2, ux, uy, in, out, c, clear);
    }

    private void cap(VertexConsumer vc, Matrix4f m, float x, float y, float ux, float uy, float in, float out, int c, int clear) {
        int seg = 6;
        float base = (float) Math.atan2(uy, ux) - (float) (Math.PI / 2);
        for (int i = 0; i < seg; i++) {
            float a0 = base + (float) Math.PI * i / seg;
            float a1 = base + (float) Math.PI * (i + 1) / seg;
            float c0 = (float) Math.cos(a0), s0 = (float) Math.sin(a0);
            float c1 = (float) Math.cos(a1), s1 = (float) Math.sin(a1);
            tri(vc, m, x, y, c, x + c0 * in, y + s0 * in, c, x + c1 * in, y + s1 * in, c);
            quad(vc, m, x + c0 * in, y + s0 * in, c, x + c1 * in, y + s1 * in, c,
                    x + c1 * out, y + s1 * out, clear, x + c0 * out, y + s0 * out, clear);
        }
    }

    /** Filled convex polygon (fan from the first point), no feathering. */
    public void polygon(float[] xs, float[] ys, int n, int color) {
        int c = tint(color);
        if (n < 3 || Colors.alpha(c) == 0) {
            return;
        }
        VertexConsumer vc = shapes();
        Matrix4f m = matrix();
        for (int i = 1; i < n - 1; i++) {
            tri(vc, m, xs[0], ys[0], c, xs[i], ys[i], c, xs[i + 1], ys[i + 1], c);
        }
    }

    /**
     * Lit part of a moon disc. {@code fullness}: 0 = new moon, 1 = half, 2 = full; the lit side faces
     * left before {@code rotation} (radians) is applied.
     */
    public void crescent(float cx, float cy, float r, float fullness, float rotation, int color) {
        int c = tint(color);
        if (Colors.alpha(c) == 0 || r <= 0) {
            return;
        }
        VertexConsumer vc = shapes();
        Matrix4f m = matrix();
        int rows = Math.max(12, Math.min(64, (int) (r * pxPerUnit * 0.6f) + 10));
        float cos = (float) Math.cos(rotation), sin = (float) Math.sin(rotation);
        float k = Math.max(0f, Math.min(2f, fullness)) - 1f;
        float f = px() * 0.7f;
        int clear = c & 0x00FFFFFF;
        float plx = 0, ply = 0, ptx = 0, pty = 0, pfx = 0, pfy = 0;
        for (int i = 0; i <= rows; i++) {
            double th = -Math.PI / 2 + Math.PI * i / rows;
            float ys = r * (float) Math.sin(th);
            float span = r * (float) Math.cos(th);
            float lx = -span, tx = k * span;
            float fx = -(span + f);
            float fy = (r + f) * (float) Math.sin(th);
            float rlx = cx + lx * cos - ys * sin, rly = cy + lx * sin + ys * cos;
            float rtx = cx + tx * cos - ys * sin, rty = cy + tx * sin + ys * cos;
            float rfx = cx + fx * cos - fy * sin, rfy = cy + fx * sin + fy * cos;
            if (i > 0) {
                quad(vc, m, plx, ply, c, rlx, rly, c, rtx, rty, c, ptx, pty, c);
                quad(vc, m, plx, ply, c, rlx, rly, c, rfx, rfy, clear, pfx, pfy, clear);
            }
            plx = rlx;
            ply = rly;
            ptx = rtx;
            pty = rty;
            pfx = rfx;
            pfy = rfy;
        }
    }

    /**
     * A moon in phase {@code f} (0 new, 1 full; see {@link MoonPhase}): the night side as a disc in
     * {@code darkColor}, then the lit part in {@code litColor} row by row, one row per physical pixel, with the
     * edges of every row anti-aliased by partial alpha. The light is on the right; {@code waning} mirrors it.
     */
    public void moonPhase(float cx, float cy, float r, float f, boolean waning, int litColor, int darkColor) {
        if (r <= 0f) {
            return;
        }
        float fill = MoonPhase.clamp01(f);
        if (fill < 0.999f && Colors.alpha(tint(darkColor)) > 0) {
            circle(cx, cy, r, darkColor);
        }
        int lit = tint(litColor);
        if (Colors.alpha(lit) == 0 || fill <= 0.001f) {
            return;
        }
        if (fill >= 0.999f) {
            circle(cx, cy, r, litColor);
            return;
        }
        VertexConsumer vc = shapes();
        Matrix4f m = matrix();
        float step = px();
        float top = (float) Math.floor((cy - r) * pxPerUnit) / pxPerUnit;
        int rows = (int) Math.ceil((cy + r - top) * pxPerUnit);
        float side = waning ? -1f : 1f;
        for (int i = 0; i < rows; i++) {
            float y0 = top + i * step;
            float y1 = y0 + step;
            int n = MoonPhase.row(r, y0 - cy, y1 - cy, fill, step, moonX, moonA);
            for (int k = 0; k + 1 < n; k++) {
                float a0 = moonA[k];
                float a1 = moonA[k + 1];
                if (a0 <= 0.002f && a1 <= 0.002f) {
                    continue;
                }
                float x0 = cx + side * moonX[k];
                float x1 = cx + side * moonX[k + 1];
                int c0 = Colors.fade(lit, a0);
                int c1 = Colors.fade(lit, a1);
                quad(vc, m, x0, y0, c0, x1, y0, c1, x1, y1, c1, x0, y1, c0);
            }
        }
    }

    /** Quad strip between two polylines (used for ridges and the moon terminator). */
    public void strip(float[] ax, float[] ay, float[] bx, float[] by, int n, int colorA, int colorB) {
        int ca = tint(colorA), cb = tint(colorB);
        if (n < 2) {
            return;
        }
        VertexConsumer vc = shapes();
        Matrix4f m = matrix();
        for (int i = 0; i < n - 1; i++) {
            quad(vc, m, ax[i], ay[i], ca, ax[i + 1], ay[i + 1], ca, bx[i + 1], by[i + 1], cb, bx[i], by[i], cb);
        }
    }

    // ---- textures -------------------------------------------------------------------------------

    /**
     * Draws a texture region at float coordinates (nearest filtering keeps pixel art crisp).
     * {@code u, v, rw, rh} are texels of a {@code tw × th} texture.
     */
    public void texture(net.minecraft.util.Identifier id, float x, float y, float w, float h, int u, int v, int rw, int rh,
                        int tw, int th) {
        if (id == null || w <= 0 || h <= 0 || alpha <= 0.01f) {
            return;
        }
        flush();
        net.minecraft.client.util.math.MatrixStack m = ctx.getMatrices();
        m.push();
        m.translate(x, y, 0f);
        m.scale(w / rw, h / rh, 1f);
        com.mojang.blaze3d.systems.RenderSystem.enableBlend();
        ctx.setShaderColor(1f, 1f, 1f, alpha);
        ctx.drawTexture(id, 0, 0, rw, rh, u, v, rw, rh, tw, th);
        ctx.setShaderColor(1f, 1f, 1f, 1f);
        com.mojang.blaze3d.systems.RenderSystem.disableBlend();
        m.pop();
    }

    // ---- clipping -------------------------------------------------------------------------------

    /**
     * Clips to a rect given in drawing units. {@code unitToGui} converts units to GUI pixels
     * (DrawContext scissors ignore the matrix stack).
     */
    public void scissor(float x, float y, float w, float h, float unitToGui, float offsetX, float offsetY) {
        flush();
        int x1 = (int) Math.floor((x + offsetX) * unitToGui);
        int y1 = (int) Math.floor((y + offsetY) * unitToGui);
        int x2 = (int) Math.ceil((x + offsetX + w) * unitToGui);
        int y2 = (int) Math.ceil((y + offsetY + h) * unitToGui);
        ctx.enableScissor(x1, y1, Math.max(x1, x2), Math.max(y1, y2));
    }

    public void endScissor() {
        flush();
        ctx.disableScissor();
    }
}
