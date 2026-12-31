package dev.phasecore.compat;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderType;
import org.joml.Matrix4f;

/**
 * Where the shapes of {@code Gfx} go: flat quads with a colour per corner, in the GUI layer. Used on the render thread
 * by one drawing pass at a time.
 */
public final class GuiShapes {
    private VertexConsumer buffer;
    private Matrix4f matrix;

    /** The next vertices belong to a shape under the current transform. */
    public void start(GuiGraphics context) {
        buffer = context.bufferSource().getBuffer(RenderType.gui());
        matrix = context.pose().last().pose();
    }

    public void vertex(float x, float y, int color) {
        //? if >=1.21 {
        buffer.addVertex(matrix, x, y, 0f).setColor(color);
        //?} else {
        /*buffer.vertex(matrix, x, y, 0f).color(color).endVertex();
        *///?}
    }

    /** Sends out the shapes and everything else that still waits in the GUI. */
    public void flush(GuiGraphics context) {
        context.flush();
    }
}
