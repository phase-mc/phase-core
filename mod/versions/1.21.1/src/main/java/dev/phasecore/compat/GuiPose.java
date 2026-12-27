package dev.phasecore.compat;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.phasecore.ui.render.Txt;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;

/**
 * The transform of GUI drawing. The game keeps it in a stack of its own whose type differs between Minecraft versions,
 * so the interface goes through these few calls and never touches the stack itself.
 */
public final class GuiPose {
    private GuiPose() {
    }

    public static void push(GuiGraphics context) {
        context.pose().pushPose();
    }

    public static void pop(GuiGraphics context) {
        context.pose().popPose();
    }

    public static void translate(GuiGraphics context, float x, float y) {
        context.pose().translate(x, y, 0f);
    }

    public static void scale(GuiGraphics context, float x, float y) {
        context.pose().scale(x, y, 1f);
    }

    /** Lifts what follows above things the game has drawn or will draw at a lower height. */
    public static void raise(GuiGraphics context, float z) {
        context.pose().translate(0f, 0f, z);
    }

    /** Everything drawn so far stays below everything drawn from here on, whatever its height. */
    public static void cut(GuiGraphics context) {
        context.flush();
        RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
    }

    /** Pushes a transform for one line of text: texel to pixel, its origin on a whole pixel (see {@link Txt#snapTextMatrix}). */
    public static void pushText(GuiGraphics context, float x, float y, int yPixelOffset, float glyphScale, int fbW, int fbH, double guiScale) {
        PoseStack m = context.pose();
        Matrix4f current = m.last().pose();
        m.pushPose();
        Txt.snapTextMatrix(current, x, y, yPixelOffset, glyphScale, fbW, fbH, guiScale, m.last().pose());
    }
}
