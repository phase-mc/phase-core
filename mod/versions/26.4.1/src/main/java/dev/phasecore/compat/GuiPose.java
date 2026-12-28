package dev.phasecore.compat;

import dev.phasecore.ui.render.Txt;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.joml.Matrix3x2fStack;
import org.joml.Matrix4f;

/**
 * The transform of GUI drawing. The game keeps it in a stack of its own whose type differs between Minecraft versions,
 * so the interface goes through these few calls and never touches the stack itself. Here the GUI is flat: what is drawn
 * later lies above, and there is no height.
 */
public final class GuiPose {
    private static final Matrix4f CURRENT = new Matrix4f();
    private static final Matrix4f TEXT = new Matrix4f();

    private GuiPose() {
    }

    public static void push(GuiGraphicsExtractor context) {
        context.pose().pushMatrix();
    }

    public static void pop(GuiGraphicsExtractor context) {
        context.pose().popMatrix();
    }

    public static void translate(GuiGraphicsExtractor context, float x, float y) {
        context.pose().translate(x, y);
    }

    public static void scale(GuiGraphicsExtractor context, float x, float y) {
        context.pose().scale(x, y);
    }

    /** Lifts what follows above things the game has drawn or will draw at a lower height; later is higher here anyway. */
    public static void raise(GuiGraphicsExtractor context, float z) {
    }

    /** Everything drawn so far stays below everything drawn from here on, whatever its height. */
    public static void cut(GuiGraphicsExtractor context) {
        context.nextStratum();
    }

    /** Pushes a transform for one line of text: texel to pixel, its origin on a whole pixel (see {@link Txt#snapTextMatrix}). */
    public static void pushText(GuiGraphicsExtractor context, float x, float y, int yPixelOffset, float glyphScale, int fbW, int fbH, double guiScale) {
        Matrix3x2fStack m = context.pose();
        CURRENT.identity().m00(m.m00()).m01(m.m01()).m10(m.m10()).m11(m.m11()).m30(m.m20()).m31(m.m21());
        m.pushMatrix();
        Txt.snapTextMatrix(CURRENT, x, y, yPixelOffset, glyphScale, fbW, fbH, guiScale, TEXT);
        m.set(TEXT.m00(), TEXT.m01(), TEXT.m10(), TEXT.m11(), TEXT.m30(), TEXT.m31());
    }
}
