package dev.phasecore.ui.screen;

import dev.phasecore.PhaseCoreClient;
import dev.phasecore.compat.GameScreen;
import dev.phasecore.compat.GuiPose;
import dev.phasecore.ui.Ui;
import dev.phasecore.ui.UiScale;
import dev.phasecore.ui.core.Anim;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.core.Motion;
import dev.phasecore.ui.render.Gfx;
import dev.phasecore.ui.render.Txt;
import dev.phasecore.ui.sky.SkyRenderer;
import dev.phasecore.ui.sky.SkyTheme;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

/**
 * Base of every Phase screen: integer UI scale, the shared backdrop (sky theme, or the blurred world
 * in game), immediate-mode input, one popover at a time and a toast line.
 */
public abstract class PhaseScreen extends GameScreen {
    //? if <1.21 {
    /*private static final net.minecraft.client.renderer.PanoramaRenderer PANORAMA =
            new net.minecraft.client.renderer.PanoramaRenderer(net.minecraft.client.gui.screens.TitleScreen.CUBE_MAP);
    private static final net.minecraft.resources.ResourceLocation PANORAMA_OVERLAY =
            new net.minecraft.resources.ResourceLocation("textures/gui/title/background/panorama_overlay.png");
    *///?}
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

    protected PhaseScreen(Component title, Screen parent) {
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
        return minecraft != null && minecraft.level != null;
    }

    protected SkyTheme theme() {
        return SkyTheme.byId(PhaseCoreClient.get().config().data().theme);
    }

    /** Background below the UI. Default: blurred world in game, sky theme in menus. */
    protected void renderBackdrop(GuiGraphics context, Gfx g, float delta) {
        if (inWorld()) {
            if (!Motion.instant()) {
                blurBehind(context, delta);
            }
            g.rect(0, 0, uw, uh, Colors.withAlpha(Colors.NIGHT, 0.6f));
            return;
        }
        renderSky(context, g, delta, 1f);
    }

    protected void renderSky(GuiGraphics context, Gfx g, float delta, float legibility) {
        SkyTheme theme = theme();
        if (theme.usesPanorama()) {
            g.flush();
            GuiPose.push(context);
            GuiPose.scale(context, 1f / scale.toGuiX, 1f / scale.toGuiY);
            //? if >=26.4 {
            /*extractPanorama(context);
            *///?} else if >=26.1 {
            /*extractPanorama(context, delta);
            *///?} else if >=1.21 {
            renderPanorama(context, delta);
            //?} else {
            /*PANORAMA.render(delta, 1f);
            com.mojang.blaze3d.systems.RenderSystem.enableBlend();
            context.blit(PANORAMA_OVERLAY, 0, 0, width, height, 0f, 0f, 16, 128, 16, 128);
            *///?}
            if (!Motion.instant()) {
                blurBehind(context, delta);
            }
            GuiPose.pop(context);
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
    protected void frame(GuiGraphics context, int mouseX, int mouseY, float delta) {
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
        GuiPose.push(context);
        GuiPose.scale(context, scale.toGuiX, scale.toGuiY);
        Gfx g = Gfx.begin(context, scale.pixels);
        renderBackdrop(context, g, delta);

        float open = opening.get();
        g.pushAlpha(open);
        g.flush();
        GuiPose.push(context);
        GuiPose.translate(context, 0f, g.snap((1f - open) * 6f));
        ui.layer(0);
        renderUi(g, mx, my, delta);
        g.flush();
        GuiPose.pop(context);
        g.popAlpha();

        renderPopover(g);
        renderToast(g);
        g.flush();
        GuiPose.pop(context);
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
        GuiPose.cut(g.ctx());
        float t = popoverAnim.get();
        float[] b = popover.bounds(uw, uh);
        float x = Math.max(6, Math.min(uw - b[2] - 6, b[0]));
        float y = Math.max(6, Math.min(uh - b[3] - 6, b[1]));
        g.flush();
        GuiPose.push(g.ctx());
        float s = 0.985f + 0.015f * t;
        GuiPose.translate(g.ctx(), x + b[2] / 2f, y + b[3] / 2f - 3f * (1f - t));
        GuiPose.scale(g.ctx(), s, s);
        GuiPose.translate(g.ctx(), -(x + b[2] / 2f), -(y + b[3] / 2f));
        g.pushAlpha(t);
        ui.layer(1);
        ui.block("popover", x, y, b[2], b[3]);
        popover.render(g, ui, x, y, b[2], b[3]);
        g.popAlpha();
        g.flush();
        GuiPose.pop(g.ctx());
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
    protected boolean press(double mouseX, double mouseY, int button) {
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
    protected boolean release(double mouseX, double mouseY, int button) {
        float x = scale.toUnitsX(mouseX);
        float y = scale.toUnitsY(mouseY);
        boolean handled = ui.mouseUp(x, y, button);
        return onMouseUp(x, y, button) || handled;
    }

    @Override
    protected boolean drag(double mouseX, double mouseY, int button, double deltaX, double deltaY) {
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
    protected boolean key(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE && popover != null) {
            closePopover();
            return true;
        }
        if (onKey(keyCode, scanCode, modifiers)) {
            return true;
        }
        return super.key(keyCode, scanCode, modifiers);
    }

    @Override
    protected boolean typed(char chr) {
        return onChar(chr);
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
    public void onClose() {
        if (minecraft != null) {
            minecraft.setScreen(parent);
        }
    }

    @Override
    public void removed() {
        PhaseCoreClient.get().config().flush();
    }
}
