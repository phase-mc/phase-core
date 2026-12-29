package dev.phasecore.compat;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import org.joml.Matrix3x2f;
//? if >=26.4 {
/*import net.minecraft.client.gui.GuiPipeline;
*///?} else {
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import net.minecraft.client.renderer.RenderPipelines;
//?}

import java.util.Arrays;

/**
 * Where the shapes of {@code Gfx} go: flat quads with a colour per corner, in the GUI layer. Used on the render thread
 * by one drawing pass at a time.
 *
 * <p>The game collects the whole GUI first and draws it at the end of the frame. Shapes in a row are collected into one
 * run, which is handed over as a single element: when the drawing pass asks for it, or as soon as anything else is about
 * to be handed over or the clip area changes (see GuiRenderStateMixin), so the order of drawing is always kept.
 */
public final class GuiShapes {
    // vertices of all runs of the frame, already in GUI coordinates
    private static float[] xy = new float[8192];
    private static int[] colors = new int[4096];
    private static int count;

    // the open run
    private static GuiGraphics pending;
    private static int first;
    private static float minX;
    private static float minY;
    private static float maxX;
    private static float maxY;

    private final Matrix3x2f matrix = new Matrix3x2f();

    /** Shapes of the frame before have been drawn; called once at the start of a frame. */
    public static void newFrame() {
        pending = null;
        count = 0;
        first = 0;
    }

    /** The next vertices belong to a shape under the current transform. */
    public void start(GuiGraphics context) {
        if (pending != context) {
            send();
            pending = context;
            first = count;
            minX = minY = Float.POSITIVE_INFINITY;
            maxX = maxY = Float.NEGATIVE_INFINITY;
        }
        matrix.set(context.pose());
    }

    public void vertex(float x, float y, int color) {
        if (count == colors.length) {
            colors = Arrays.copyOf(colors, count * 2);
            xy = Arrays.copyOf(xy, count * 4);
        }
        float gx = matrix.m00 * x + matrix.m10 * y + matrix.m20;
        float gy = matrix.m01 * x + matrix.m11 * y + matrix.m21;
        xy[count * 2] = gx;
        xy[count * 2 + 1] = gy;
        colors[count++] = color;
        minX = Math.min(minX, gx);
        minY = Math.min(minY, gy);
        maxX = Math.max(maxX, gx);
        maxY = Math.max(maxY, gy);
    }

    /** Sends out the shapes that still wait. */
    public void flush(GuiGraphics context) {
        send();
    }

    /** Hands the open run over to the game. */
    public static void send() {
        GuiGraphics context = pending;
        if (context == null) {
            return;
        }
        // closed first: handing it over comes back here through the mixin
        pending = null;
        if (count == first) {
            return;
        }
        int x = (int) Math.floor(minX);
        int y = (int) Math.floor(minY);
        ScreenRectangle bounds = new ScreenRectangle(x, y, (int) Math.ceil(maxX) - x, (int) Math.ceil(maxY) - y);
        ScreenRectangle clip = context.scissorStack.peek();
        if (clip != null) {
            bounds = clip.intersection(bounds);
        }
        if (bounds != null) {
            context.guiRenderState.addGuiElement(new Run(first, count, clip, bounds));
        }
    }

    private record Run(int from, int to, ScreenRectangle scissorArea, ScreenRectangle bounds) implements GuiElementRenderState {
        @Override
        public void buildVertices(VertexConsumer vertices) {
            float[] p = xy;
            int[] c = colors;
            for (int i = from; i < to; i++) {
                vertices.addVertex(p[i * 2], p[i * 2 + 1], 0f).setColor(c[i]);
            }
        }

        @Override
        //? if >=26.4 {
        /*public GuiPipeline pipeline() {
            return GuiPipeline.DEFAULT;
        }
        *///?} else {
        public RenderPipeline pipeline() {
            return RenderPipelines.GUI;
        }
        //?}

        @Override
        public TextureSetup textureSetup() {
            return TextureSetup.noTexture();
        }
    }
}
