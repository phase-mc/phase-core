package dev.phasecore.ui;

import dev.phasecore.PhaseCoreClient;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.util.Window;
import org.lwjgl.glfw.GLFW;

/**
 * UI scale of the Phase screens, independent of the vanilla GUI scale.
 *
 * <p>One UI unit is two CSS pixels of the launcher: at 100 % system scaling a unit is 2 physical pixels,
 * at 150 % it is 3, exactly like the launcher window on the same display. So a 1920×1080 window shows a
 * 960×540 canvas and a 1280×720 window a 640×360 one, with the same physical size of text and buttons as
 * the launcher. When the window is too small for the 640×360 minimum, the scale goes down (to quarter
 * steps) so everything still fits.
 */
public final class UiScale {
    public static final int MIN_W = 640;
    public static final int MIN_H = 360;
    /** Launcher CSS pixels per UI unit. */
    public static final float CSS_PER_UNIT = 2f;

    /** Physical pixels per UI unit (a multiple of 0.25, at least 1). */
    public final float pixels;
    /** UI units to GUI pixels (exact per-axis factors matching GameRenderer's orthographic projection). */
    public final float toGui;
    public final float toGuiX;
    public final float toGuiY;
    public final float width;
    public final float height;
    public final int framebufferW;
    public final int framebufferH;
    public final double guiScale;
    public final float userScale;

    private UiScale(float pixels, float toGuiX, float toGuiY, float width, float height,
                    int framebufferW, int framebufferH, double guiScale, float userScale) {
        this.pixels = pixels;
        this.toGui = toGuiX;
        this.toGuiX = toGuiX;
        this.toGuiY = toGuiY;
        this.width = width;
        this.height = height;
        this.framebufferW = framebufferW;
        this.framebufferH = framebufferH;
        this.guiScale = guiScale;
        this.userScale = userScale;
    }

    public static UiScale current() {
        Window window = MinecraftClient.getInstance().getWindow();
        int fbW = Math.max(1, window.getFramebufferWidth());
        int fbH = Math.max(1, window.getFramebufferHeight());
        float user = configuredScale();
        float pixels = pixelsPerUnit(fbW, fbH, contentScale(window.getHandle()), user);
        double gui = Math.max(1.0, window.getScaleFactor());
        double[] px = physicalPixelTransform(fbW, fbH, gui);
        float toGuiX = (float) (pixels * px[0]);
        float toGuiY = (float) (pixels * px[1]);
        return new UiScale(pixels, toGuiX, toGuiY, fbW / pixels, fbH / pixels, fbW, fbH, gui, user);
    }

    /** True when the current window size, GUI scale and Phase UI scale preference still match this instance. */
    public boolean matchesCurrent() {
        Window window = MinecraftClient.getInstance().getWindow();
        return framebufferW == Math.max(1, window.getFramebufferWidth())
                && framebufferH == Math.max(1, window.getFramebufferHeight())
                && Double.compare(guiScale, Math.max(1.0, window.getScaleFactor())) == 0
                && Float.compare(userScale, configuredScale()) == 0;
    }

    private static float configuredScale() {
        PhaseCoreClient core = PhaseCoreClient.get();
        return core != null && core.config() != null ? core.config().data().uiScale : 0f;
    }

    /**
     * Exact conversion factors between GUI coordinates and physical framebuffer pixels, matching
     * {@code GameRenderer}'s orthographic projection {@code ortho(0, (float)(fbW / gui), (float)(fbH / gui), 0)}.
     *
     * @return {@code {pxToGuiX, pxToGuiY, guiToPxX, guiToPxY}}
     */
    public static double[] physicalPixelTransform(int fbW, int fbH, double guiScale) {
        double x = pxToGui(fbW, guiScale);
        double y = pxToGui(fbH, guiScale);
        return new double[]{x, y, 1.0 / x, 1.0 / y};
    }

    /** GUI units per physical pixel along one axis of the game's projection (see above). */
    public static double pxToGui(int framebuffer, double guiScale) {
        int safe = Math.max(1, framebuffer);
        double ortho = (float) (safe / Math.max(1.0, guiScale));
        return ortho / safe;
    }

    /** The scale rule, separate from GLFW so it can be tested. */
    public static float pixelsPerUnit(int framebufferW, int framebufferH, float systemScale) {
        return pixelsPerUnit(framebufferW, framebufferH, systemScale, 0f);
    }

    /** Scale rule with an optional user multiplier (0 = auto, otherwise 0.75..1.5). */
    public static float pixelsPerUnit(int framebufferW, int framebufferH, float systemScale, float userScale) {
        float mul = userScale > 0f ? Math.max(0.75f, Math.min(1.5f, userScale)) : 1f;
        float wanted = CSS_PER_UNIT * Math.max(1f, systemScale) * mul;
        float fit = Math.min(framebufferW / (float) MIN_W, framebufferH / (float) MIN_H);
        float pixels = Math.min(wanted, fit);
        return Math.max(1f, (float) Math.floor(pixels * 4f) / 4f);
    }

    /** The display scaling of the monitor the window is on (1.0 at 100 %, 1.5 at 150 %). */
    private static float contentScale(long handle) {
        float[] x = new float[1];
        float[] y = new float[1];
        try {
            GLFW.glfwGetWindowContentScale(handle, x, y);
        } catch (Throwable e) {
            return 1f;
        }
        float s = Math.max(x[0], y[0]);
        return Float.isFinite(s) && s > 0f ? Math.min(s, 4f) : 1f;
    }

    /** Snaps a UI-unit coordinate to the nearest whole physical pixel. */
    public float snap(float units) {
        return Math.round(units * pixels) / pixels;
    }

    public float toUnits(double guiCoordinate) {
        return (float) (guiCoordinate / toGui);
    }

    public float toUnitsX(double guiX) {
        return (float) (guiX / toGuiX);
    }

    public float toUnitsY(double guiY) {
        return (float) (guiY / toGuiY);
    }
}
