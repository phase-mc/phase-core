package dev.phasecore.compat;

import com.mojang.blaze3d.vertex.VertexConsumer;
//? if >=1.21.4
/*import dev.phasecore.mixin.GuiBuffersAccessor;*/
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.MultiBufferSource;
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
        buffer = source(context).getBuffer(RenderType.gui());
        matrix = context.pose().last().pose();
    }

    public void vertex(float x, float y, int color) {
        //? if >=1.21 {
        buffer.addVertex(matrix, x, y, 0f).setColor(color);
        //?} else {
        /*buffer.vertex(matrix, x, y, 0f).color(color).endVertex();
        *///?}
    }

    /** The buffers of the GUI: what is put into them is drawn together, one kind after another. */
    static MultiBufferSource source(GuiGraphics context) {
        //? if >=1.21.4 {
        /*return ((GuiBuffersAccessor) context).phasecore$bufferSource();
        *///?} else
        return context.bufferSource();
    }

    /** Sends out the shapes and everything else that still waits in the GUI. */
    public void flush(GuiGraphics context) {
        context.flush();
    }
}
