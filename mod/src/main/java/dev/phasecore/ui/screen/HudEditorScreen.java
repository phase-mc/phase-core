package dev.phasecore.ui.screen;

import dev.phasecore.PhaseCoreClient;
import dev.phasecore.compat.GameCompat;
import dev.phasecore.compat.GuiPose;
import dev.phasecore.config.HudPosition;
import dev.phasecore.hud.HudElement;
import dev.phasecore.hud.HudManager;
import dev.phasecore.module.Module;
import dev.phasecore.ui.W;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.core.Motion;
import dev.phasecore.ui.core.ThemeAccent;
import dev.phasecore.ui.render.Gfx;
import dev.phasecore.ui.render.Icons.Icon;
import dev.phasecore.ui.render.Txt;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * HUD editor: drag widgets with the mouse (they glide to snapped spots), alignment guides for screen
 * center, edges and other widgets, mouse wheel for scale, live values, reset to the clean default layout.
 */
public final class HudEditorScreen extends PhaseScreen {
    private static final float SNAP = 4f;
    private static final float EDGE = 4f;

    private HudElement selected;
    private HudElement dragging;
    private double grabX;
    private double grabY;
    private final Map<HudElement, float[]> shown = new HashMap<>();
    private float guideX = Float.NaN;
    private float guideY = Float.NaN;
    private boolean guideXCenter;
    private boolean guideYCenter;

    public HudEditorScreen(Screen parent) {
        super(Component.translatable("phase-core.editor.title"), parent);
    }

    @Override
    public boolean hidesGameHud() {
        return true;
    }

    private List<HudElement> elements() {
        List<HudElement> list = new ArrayList<>();
        for (HudElement e : PhaseCoreClient.get().hud().elements()) {
            if (e.owner().isActive()) {
                list.add(e);
            }
        }
        return list;
    }

    private float gui() {
        return (float) minecraft.getWindow().getGuiScale();
    }

    @Override
    protected void renderBackdrop(GuiGraphics context, Gfx g, float delta) {
        if (inWorld()) {
            g.rect(0, 0, uw, uh, Colors.withAlpha(Colors.NIGHT, 0.25f));
        } else {
            renderSky(context, g, delta, 0f);
            g.rect(0, 0, uw, uh, Colors.withAlpha(Colors.NIGHT, 0.35f));
        }
    }

    @Override
    protected void renderUi(Gfx g, float mx, float my, float delta) {
        int sw = width;
        int sh = height;
        // widgets are laid out in GUI pixels, like the real HUD
        g.flush();
        GuiPose.push(g.ctx());
        float back = 1f / scale.toGui;
        GuiPose.scale(g.ctx(), back, back);
        float before = g.pxPerUnit();
        g.setPxPerUnit(gui());
        grid(g, sw, sh);
        float gmx = mx * scale.toGui;
        float gmy = my * scale.toGui;
        List<HudElement> list = elements();
        HudElement hover = null;
        for (HudElement e : list) {
            Txt.beginHud(gui() * e.scaleValue());
            e.update(minecraft, true);
            Txt.endHud();
            int w = e.scaledWidth();
            int h = e.scaledHeight();
            float tx = e.x(sw);
            float ty = e.y(sh);
            float[] pos = shown.computeIfAbsent(e, k -> new float[]{tx, ty});
            float k = Motion.reduced() || Motion.instant() ? 1f : 1f - (float) Math.exp(-Motion.frameSeconds() * 28f);
            pos[0] += (tx - pos[0]) * k;
            pos[1] += (ty - pos[1]) * k;
            HudManager.draw(g, e, minecraft, pos[0], pos[1], true);
            boolean hot = gmx >= tx && gmx < tx + w && gmy >= ty && gmy < ty + h;
            if (hot) {
                hover = e;
            }
            if (e == selected) {
                g.stroke(pos[0] - 2, pos[1] - 2, w + 4, h + 4, 3f, g.px(), ThemeAccent.current());
            } else if (hot && dragging == null) {
                g.stroke(pos[0] - 2, pos[1] - 2, w + 4, h + 4, 3f, g.px(), 0x40EDE9E1);
            }
        }
        guides(g, sw, sh);
        HudElement tagged = dragging != null ? dragging : (selected != null ? selected : hover);
        if (tagged != null && shown.containsKey(tagged)) {
            float[] pos = shown.get(tagged);
            String tag = Txt.tr(tagged.nameKey()) + " · " + Math.round(tagged.scaleValue() * 100) + "%";
            float tw = Txt.width(g, tag, 0.75f) + 8;
            float ty = pos[1] - 13 < 0 ? pos[1] + tagged.scaledHeight() + 3 : pos[1] - 13;
            g.round(pos[0], ty, tw, 10, 3f, Colors.withAlpha(Colors.SURFACE_1, 0.9f));
            Txt.draw(g, tag, pos[0] + 4, ty + 2.5f, 0.75f, Colors.BONE);
        }
        g.flush();
        g.setPxPerUnit(before);
        GuiPose.pop(g.ctx());
        toolbar(g, list.isEmpty());
    }

    private void grid(Gfx g, int sw, int sh) {
        if (dragging == null) {
            return;
        }
        int c = 0x0AEDE9E1;
        for (int x = 0; x < sw; x += 16) {
            g.rect(x, 0, g.px(), sh, c);
        }
        for (int y = 0; y < sh; y += 16) {
            g.rect(0, y, sw, g.px(), c);
        }
    }

    private void guides(Gfx g, int sw, int sh) {
        if (dragging == null) {
            return;
        }
        if (!Float.isNaN(guideX)) {
            g.rect(g.snap(guideX), 0, g.px(), sh, guideXCenter ? Colors.withAlpha(ThemeAccent.current(), 0.85f) : Colors.withAlpha(Colors.BONE, 0.5f));
        }
        if (!Float.isNaN(guideY)) {
            g.rect(0, g.snap(guideY), sw, g.px(), guideYCenter ? Colors.withAlpha(ThemeAccent.current(), 0.85f) : Colors.withAlpha(Colors.BONE, 0.5f));
        }
    }

    private void toolbar(Gfx g, boolean empty) {
        if (empty) {
            float cy = uh / 2f - 30;
            Txt.drawCenter(g, Txt.bold(Txt.tr("phase-core.editor.empty")), uw / 2f, cy, Txt.BODY, Colors.BONE);
            Txt.drawCenter(g, Txt.tr("phase-core.editor.empty_hint"), uw / 2f, cy + 14, Txt.SMALL, Colors.DUST);
            float bw = 150;
            W.secondary(ui, g, "editor#modules", (uw - bw) / 2f, cy + 28, bw, W.BUTTON_H, Txt.tr("phase-core.editor.open_modules"),
                    Icon.HUD, true, () -> minecraft.setScreen(new ModulesScreen(this)));
        }
        float bw = 112;
        float gap = 8;
        float total = bw * 2 + gap;
        float x = (uw - total) / 2f;
        float y = uh - W.BUTTON_H - 14;
        // the bar grows with the hint text (RU is longer than EN) and stays inside the screen
        String hint = Txt.tr("phase-core.editor.hint");
        float barW = Math.min(uw - 16, Math.max(total + 24, Txt.width(g, hint, Txt.SMALL) + 32));
        float barX = (uw - barW) / 2f;
        g.panel(barX, y - 24, barW, W.BUTTON_H + 36, W.CARD_R, Colors.withAlpha(Colors.SURFACE_1, 0.88f), Colors.LINE_STRONG);
        ui.block("editor#bar", barX, y - 24, barW, W.BUTTON_H + 36);
        Txt.drawCenter(g, Txt.fit(g, hint, Txt.SMALL, barW - 24), uw / 2f, y - 15, Txt.SMALL, Colors.DUST);
        W.secondary(ui, g, "editor#reset", x, y, bw, W.BUTTON_H, Txt.tr("phase-core.editor.reset"), Icon.REFRESH, true, this::reset);
        W.primary(ui, g, "editor#done", x + bw + gap, y, bw, W.BUTTON_H, Txt.tr("phase-core.editor.done"), Icon.CHECK, true, this::onClose);
    }

    private void reset() {
        for (HudElement e : PhaseCoreClient.get().hud().elements()) {
            e.resetPosition();
        }
        selected = null;
        Module.changed();
        toast(Txt.tr("phase-core.editor.reset_done"));
    }

    private HudElement at(double gx, double gy) {
        List<HudElement> list = elements();
        for (int i = list.size() - 1; i >= 0; i--) {
            HudElement e = list.get(i);
            int x = e.x(width);
            int y = e.y(height);
            if (gx >= x && gx < x + e.scaledWidth() && gy >= y && gy < y + e.scaledHeight()) {
                return e;
            }
        }
        return null;
    }

    @Override
    protected boolean onMouseDown(float x, float y, int button) {
        double gx = x * scale.toGui;
        double gy = y * scale.toGui;
        HudElement e = at(gx, gy);
        if (button != 0) {
            return false;
        }
        selected = e;
        if (e != null) {
            dragging = e;
            grabX = gx - e.x(width);
            grabY = gy - e.y(height);
            return true;
        }
        return false;
    }

    @Override
    protected boolean onMouseDrag(float x, float y, int button, float dx, float dy) {
        if (dragging == null || button != 0) {
            return false;
        }
        double gx = x * scale.toGui;
        double gy = y * scale.toGui;
        int w = dragging.scaledWidth();
        int h = dragging.scaledHeight();
        float nx = (float) (gx - grabX);
        float ny = (float) (gy - grabY);
        guideX = Float.NaN;
        guideY = Float.NaN;
        if (!GameCompat.shiftDown()) {
            float[] sx = snapAxis(nx, w, width, true);
            nx = sx[0];
            guideX = sx[1];
            guideXCenter = sx[2] > 0;
            float[] sy = snapAxis(ny, h, height, false);
            ny = sy[0];
            guideY = sy[1];
            guideYCenter = sy[2] > 0;
        }
        int ix = Math.max(0, Math.min(width - w, Math.round(nx)));
        int iy = Math.max(0, Math.min(height - h, Math.round(ny)));
        dragging.setPosition(HudPosition.fromAbsolute(ix, iy, w, h, width, height, dragging.scaleValue()));
        return true;
    }

    /** Snaps a start coordinate to screen center, safe edges or other widgets. Returns {value, guide, isCenter}. */
    private float[] snapAxis(float start, int size, int screen, boolean horizontal) {
        List<float[]> lines = new ArrayList<>();
        lines.add(new float[]{screen / 2f, 1});
        lines.add(new float[]{EDGE, 0});
        lines.add(new float[]{screen - EDGE, 0});
        for (HudElement other : elements()) {
            if (other == dragging) {
                continue;
            }
            float o = horizontal ? other.x(width) : other.y(height);
            float os = horizontal ? other.scaledWidth() : other.scaledHeight();
            lines.add(new float[]{o, 0});
            lines.add(new float[]{o + os, 0});
            lines.add(new float[]{o + os / 2f, 0});
        }
        float best = SNAP + 1;
        float value = start;
        float guide = Float.NaN;
        float center = 0;
        float[] anchors = {0, size / 2f, size};
        for (float[] line : lines) {
            for (float a : anchors) {
                float d = Math.abs(start + a - line[0]);
                if (d < best) {
                    best = d;
                    value = line[0] - a;
                    guide = line[0];
                    center = line[1];
                }
            }
        }
        return new float[]{value, guide, center};
    }

    @Override
    protected boolean onMouseUp(float x, float y, int button) {
        if (button == 0 && dragging != null) {
            dragging = null;
            guideX = Float.NaN;
            guideY = Float.NaN;
            Module.changed();
            return true;
        }
        return false;
    }

    @Override
    protected boolean onScroll(float x, float y, float amount) {
        HudElement e = at(x * scale.toGui, y * scale.toGui);
        if (e == null) {
            e = selected;
        }
        if (e == null || amount == 0) {
            return false;
        }
        float cx = e.x(width) + e.scaledWidth() / 2f;
        float cy = e.y(height) + e.scaledHeight() / 2f;
        float next = HudPosition.clampScale(e.scaleValue() + Math.signum(amount) * 0.05f);
        e.scale.set(next);
        int w = e.scaledWidth();
        int h = e.scaledHeight();
        int nx = Math.max(0, Math.min(width - w, Math.round(cx - w / 2f)));
        int ny = Math.max(0, Math.min(height - h, Math.round(cy - h / 2f)));
        e.setPosition(HudPosition.fromAbsolute(nx, ny, w, h, width, height, next));
        selected = e;
        Module.changed();
        return true;
    }

    @Override
    protected boolean onKey(int keyCode, int scanCode, int modifiers) {
        if (selected == null) {
            return false;
        }
        int step = (modifiers & GLFW.GLFW_MOD_SHIFT) != 0 ? 10 : 1;
        int dx = keyCode == GLFW.GLFW_KEY_LEFT ? -step : keyCode == GLFW.GLFW_KEY_RIGHT ? step : 0;
        int dy = keyCode == GLFW.GLFW_KEY_UP ? -step : keyCode == GLFW.GLFW_KEY_DOWN ? step : 0;
        if (dx == 0 && dy == 0) {
            return false;
        }
        int w = selected.scaledWidth();
        int h = selected.scaledHeight();
        int nx = Math.max(0, Math.min(width - w, selected.x(width) + dx));
        int ny = Math.max(0, Math.min(height - h, selected.y(height) + dy));
        selected.setPosition(HudPosition.fromAbsolute(nx, ny, w, h, width, height, selected.scaleValue()));
        Module.changed();
        return true;
    }

    @Override
    public void removed() {
        PhaseCoreClient.get().config().save();
    }
}
