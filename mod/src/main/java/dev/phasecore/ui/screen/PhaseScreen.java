package dev.phasecore.ui.screen;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.phasecore.PhaseCoreClient;
import dev.phasecore.ui.Ui;
import dev.phasecore.ui.UiScale;
import dev.phasecore.ui.core.Anim;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.core.Motion;
import dev.phasecore.ui.render.Gfx;
import dev.phasecore.ui.render.Txt;
import dev.phasecore.ui.sky.SkyRenderer;
import dev.phasecore.ui.sky.SkyTheme;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL11;

/**
 * Base of every Phase screen: integer UI scale, the shared backdrop (sky theme, or the blurred world
 * in game), immediate-mode input, one popover at a time and a toast line.
 */
public abstract class PhaseScreen extends Screen {
    protected final Screen parent;
    protected final Ui ui = new Ui();
    protected UiScale scale;
    protected float uw;
    protected float uh;
    private final Anim opening = Anim.fade(0f, 240f);
    private Popover popover;
    private final Anim popoverAnim = Anim.fade(0f, 220f);
    private String toast;
    private double toastUntil;
    private final Anim toastAnim = Anim.fade(0f, 200f);

    /** Content drawn inside a popover; return false to close. */
    public interface Popover {
        /** Bounds in UI units: x, y, w, h. */
        float[] bounds(float screenW, float screenH);

        void render(Gfx g, Ui ui, float x, float y, float w, float h);
    }

    protected PhaseScreen(Text title, Screen parent) {
        super(title);
        this.parent = parent;
    }

    @Override
    protected void init() {
        scale = UiScale.current();
        uw = scale.width;
        uh = scale.height;
        if (opening.target() == 0f) {
            opening.snap(0f);
            opening.set(1f);
        }
    }

    /** The screen takes the place of another one, so it appears without its own fade. */
    protected void skipOpening() {
        opening.snap(1f);
    }

    /** Whether the hotbar, the bars and the chat make room while this screen is open. */
    public boolean hidesGameHud() {
        return false;
    }

    protected boolean inWorld() {
        return client != null && client.world != null;
    }

    protected SkyTheme theme() {
        return SkyTheme.byId(PhaseCoreClient.get().config().data().theme);
    }

    /** Background below the UI. Default: blurred world in game, sky theme in menus. */
    protected void renderBackdrop(DrawContext context, Gfx g, float delta) {
        if (inWorld()) {
            if (!Motion.instant()) {
                applyBlur(delta);
            }
            g.rect(0, 0, uw, uh, Colors.withAlpha(Colors.NIGHT, 0.6f));
            return;
        }
        renderSky(context, g, delta, 1f);
    }

    protected void renderSky(DrawContext context, Gfx g, float delta, float legibility) {
        SkyTheme theme = theme();
        if (theme.usesPanorama()) {
            g.flush();
            context.getMatrices().push();
            context.getMatrices().scale(1f / scale.toGuiX, 1f / scale.toGuiY, 1f);
            renderPanoramaBackground(context, delta);
            if (!Motion.instant()) {
                applyBlur(delta);
            }
            context.getMatrices().pop();
            g.rect(0, 0, uw, uh, Colors.withAlpha(Colors.NIGHT, 0.55f));
        } else {
            SkyRenderer.render(g, theme, uw, uh, ui.mx, ui.my);
        }
        if (legibility > 0f) {
            SkyRenderer.legibility(g, uw, uh, legibility);
        }
    }

    /** Draws the screen in UI units. */
    protected abstract void renderUi(Gfx g, float mouseX, float mouseY, float delta);

    @Override
    public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {
        // drawn in render()
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        if (scale == null || !scale.matchesCurrent()) {
            scale = UiScale.current();
            uw = scale.width;
            uh = scale.height;
            if (opening.target() == 0f) {
                opening.snap(0f);
                opening.set(1f);
            }
        }
        float mx = scale.toUnitsX(mouseX);
        float my = scale.toUnitsY(mouseY);
        ui.beginFrame(mx, my);
        MatrixStack m = context.getMatrices();
        m.push();
        m.scale(scale.toGuiX, scale.toGuiY, 1f);
        Gfx g = Gfx.begin(context, scale.pixels);
        renderBackdrop(context, g, delta);

        float open = opening.get();
        g.pushAlpha(open);
        g.flush();
        m.push();
        m.translate(0f, g.snap((1f - open) * 6f), 0f);
        ui.layer(0);
        renderUi(g, mx, my, delta);
        g.flush();
        m.pop();
        g.popAlpha();

        renderPopover(g);
        renderToast(g);
        g.flush();
        m.pop();
    }

    private void renderPopover(Gfx g) {
        boolean open = popover != null;
        popoverAnim.set(open);
        ui.inputLayer(open ? 1 : 0);
        if (popover == null) {
            return;
        }
        // everything below goes out first: text still waiting in the batch (a live HUD preview) would otherwise land on
        // top of the popover, and its depth would cut holes into the popover's surface
        g.flush();
        g.ctx().draw();
        RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, MinecraftClient.IS_SYSTEM_MAC);
        float t = popoverAnim.get();
        float[] b = popover.bounds(uw, uh);
        float x = Math.max(6, Math.min(uw - b[2] - 6, b[0]));
        float y = Math.max(6, Math.min(uh - b[3] - 6, b[1]));
        MatrixStack m = g.ctx().getMatrices();
        g.flush();
        m.push();
        float s = 0.985f + 0.015f * t;
        m.translate(x + b[2] / 2f, y + b[3] / 2f - 3f * (1f - t), 0f);
        m.scale(s, s, 1f);
        m.translate(-(x + b[2] / 2f), -(y + b[3] / 2f), 0f);
        g.pushAlpha(t);
        ui.layer(1);
        ui.block("popover", x, y, b[2], b[3]);
        popover.render(g, ui, x, y, b[2], b[3]);
        g.popAlpha();
        g.flush();
        m.pop();
        ui.layer(0);
    }

    private void renderToast(Gfx g) {
        boolean show = toast != null && Motion.millis() < toastUntil;
        toastAnim.set(show);
        float t = toastAnim.get();
        if (toast == null || t <= 0.01f) {
            return;
        }
        float w = Txt.width(g, toast, Txt.BODY) + 24f;
        float h = 20f;
        float x = (uw - w) / 2f;
        float y = uh - h - 14f + (1f - t) * 6f;
        g.pushAlpha(t);
        g.shadow(x, y, w, h, 6f, 0f, 2f, 2f, 10f, 0x55000000);
        g.round(x, y, w, h, 6f, Colors.withAlpha(Colors.SURFACE_1, 0.96f));
        g.stroke(x, y, w, h, 6f, g.px(), Colors.LINE_STRONG);
        Txt.draw(g, toast, x + 12f, y + (h - Txt.height(g, Txt.BODY)) / 2f, Txt.BODY, Colors.BONE);
        g.popAlpha();
    }

    public void toast(String message) {
        toast = message;
        toastUntil = Motion.millis() + 2200;
    }

    public void openPopover(Popover value) {
        if (popover == value) {
            return;
        }
        popover = value;
        popoverAnim.snap(0f);
        popoverAnim.set(1f);
    }

    public void closePopover() {
        popover = null;
    }

    public boolean popoverOpen(Popover value) {
        return popover != null && popover == value;
    }

    public boolean hasPopover() {
        return popover != null;
    }

    // ---- input ----------------------------------------------------------------------------------

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        float x = scale.toUnitsX(mouseX);
        float y = scale.toUnitsY(mouseY);
        if (popover != null && !ui.overLayer(x, y, 1)) {
            closePopover();
            ui.inputLayer(0);
            return true;
        }
        if (ui.mouseDown(x, y, button)) {
            return true;
        }
        return onMouseDown(x, y, button);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        float x = scale.toUnitsX(mouseX);
        float y = scale.toUnitsY(mouseY);
        boolean handled = ui.mouseUp(x, y, button);
        return onMouseUp(x, y, button) || handled;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double deltaX, double deltaY) {
        float x = scale.toUnitsX(mouseX);
        float y = scale.toUnitsY(mouseY);
        if (ui.mouseDrag(x, y)) {
            return true;
        }
        return onMouseDrag(x, y, button, scale.toUnitsX(deltaX), scale.toUnitsY(deltaY));
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        float x = scale.toUnitsX(mouseX);
        float y = scale.toUnitsY(mouseY);
        if (ui.mouseScroll(x, y, (float) verticalAmount)) {
            return true;
        }
        return onScroll(x, y, (float) verticalAmount);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE && popover != null) {
            closePopover();
            return true;
        }
        if (onKey(keyCode, scanCode, modifiers)) {
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char chr, int modifiers) {
        return onChar(chr) || super.charTyped(chr, modifiers);
    }

    protected boolean onMouseDown(float x, float y, int button) {
        return false;
    }

    protected boolean onMouseUp(float x, float y, int button) {
        return false;
    }

    protected boolean onMouseDrag(float x, float y, int button, float dx, float dy) {
        return false;
    }

    protected boolean onScroll(float x, float y, float amount) {
        return false;
    }

    protected boolean onKey(int keyCode, int scanCode, int modifiers) {
        return false;
    }

    protected boolean onChar(char chr) {
        return false;
    }

    @Override
    public void close() {
        if (client != null) {
            client.setScreen(parent);
        }
    }

    @Override
    public void removed() {
        PhaseCoreClient.get().config().flush();
    }
}
