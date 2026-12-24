package dev.phasecore.ui;

import dev.phasecore.module.setting.ColorSetting;
import dev.phasecore.module.setting.FloatSetting;
import dev.phasecore.ui.core.Anim;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.core.ThemeAccent;
import dev.phasecore.ui.core.Motion;
import dev.phasecore.ui.render.Controls;
import dev.phasecore.ui.render.FontTiers.Weight;
import dev.phasecore.ui.render.Gfx;
import dev.phasecore.ui.render.Icons;
import dev.phasecore.ui.render.Icons.Icon;
import dev.phasecore.ui.render.Txt;
import net.minecraft.client.util.math.MatrixStack;

import java.util.function.IntConsumer;

/** Phase widgets drawn in immediate mode. Sizes are UI units: one unit is 2 launcher CSS px (see UiScale). */
public final class W {
    public static final float BUTTON_H = 23f;
    public static final float BUTTON_R = 5f;
    public static final float SMALL_H = 18f;
    public static final float CARD_R = 6f;
    public static final float CHIP_R = 4f;
    public static final float POPOVER_R = 9f;
    public static final float MODAL_R = 10f;

    private W() {
    }

    private static void scaleAround(Gfx g, float cx, float cy, float s) {
        MatrixStack m = g.ctx().getMatrices();
        g.flush();
        m.push();
        m.translate(cx, cy, 0);
        m.scale(s, s, 1);
        m.translate(-cx, -cy, 0);
    }

    private static void unscale(Gfx g) {
        g.flush();
        g.ctx().getMatrices().pop();
    }

    // ---- buttons --------------------------------------------------------------------------------

    /** The one main action of a screen: solid accent, text in on-sun, pressed to 0.98. */
    public static void primary(Ui ui, Gfx g, String id, float x, float y, float w, float h, String label, Icon icon,
                               boolean enabled, Runnable onClick) {
        float hv = enabled ? ui.hover(id) : 0f;
        float pr = enabled ? ui.press(id) : 0f;
        float s = 1f - 0.02f * pr;
        g.pushAlpha(enabled ? 1f : 0.45f);
        if (s < 1f) {
            scaleAround(g, x + w / 2, y + h / 2, s);
        }
        int text = Controls.primary(g, x, y, w, h, BUTTON_R, hv);
        labelWithIcon(g, label, icon, x, y, w, h, text, true);
        if (s < 1f) {
            unscale(g);
        }
        g.popAlpha();
        if (enabled) {
            ui.click(id, x, y, w, h, onClick);
        }
    }

    /** Secondary button: a faint bone fill with an inner bone line. */
    public static void secondary(Ui ui, Gfx g, String id, float x, float y, float w, float h, String label, Icon icon,
                                 boolean enabled, Runnable onClick) {
        outlined(ui, g, id, x, y, w, h, label, icon, enabled, false, onClick);
    }

    public static void danger(Ui ui, Gfx g, String id, float x, float y, float w, float h, String label, Icon icon,
                              Runnable onClick) {
        outlined(ui, g, id, x, y, w, h, label, icon, true, true, 0, onClick);
    }

    /** Secondary button with a small status dot in place of the icon (e.g. an active network). */
    public static void secondaryStatus(Ui ui, Gfx g, String id, float x, float y, float w, float h, String label, int dot,
                                       Runnable onClick) {
        outlined(ui, g, id, x, y, w, h, label, null, true, false, dot, onClick);
    }

    private static void outlined(Ui ui, Gfx g, String id, float x, float y, float w, float h, String label, Icon icon,
                                 boolean enabled, boolean danger, Runnable onClick) {
        outlined(ui, g, id, x, y, w, h, label, icon, enabled, danger, 0, onClick);
    }

    private static void outlined(Ui ui, Gfx g, String id, float x, float y, float w, float h, String label, Icon icon,
                                 boolean enabled, boolean danger, int dot, Runnable onClick) {
        float hv = enabled ? ui.hover(id) : 0f;
        float pr = enabled ? ui.press(id) : 0f;
        float s = 1f - 0.02f * pr;
        g.pushAlpha(enabled ? 1f : 0.45f);
        if (s < 1f) {
            scaleAround(g, x + w / 2, y + h / 2, s);
        }
        int text = danger ? Controls.danger(g, x, y, w, h, BUTTON_R, hv) : Controls.secondary(g, x, y, w, h, BUTTON_R, hv);
        if (dot != 0) {
            float tw = Txt.width(g, label, Txt.BODY, Weight.MEDIUM);
            float sx = x + (w - (6f + 6f + tw)) / 2f;
            dot(g, sx + 3f, y + h / 2f, dot, false);
            Txt.draw(g, label, sx + 12f, y + (h - Txt.height(g, Txt.BODY)) / 2f, Txt.BODY, text, Weight.MEDIUM);
        } else {
            labelWithIcon(g, label, icon, x, y, w, h, text, false);
        }
        if (s < 1f) {
            unscale(g);
        }
        g.popAlpha();
        if (enabled) {
            ui.click(id, x, y, w, h, onClick);
        }
    }

    /** Borderless button: fill only on hover. Used in bars and lists. */
    public static void ghost(Ui ui, Gfx g, String id, float x, float y, float w, float h, String label, Icon icon,
                             boolean active, Runnable onClick) {
        float hv = ui.hover(id);
        g.round(x, y, w, h, CHIP_R, Colors.withAlpha(Colors.BONE, 0.07f * hv + (active ? 0.06f : 0f)));
        int color = active ? Colors.BONE : Colors.lerp(Colors.DUST, Colors.BONE, hv);
        labelWithIcon(g, label, icon, x, y, w, h, color, false);
        ui.click(id, x, y, w, h, onClick);
    }

    public static float labelWidth(Gfx g, String label, Icon icon, float size) {
        float w = label == null || label.isEmpty() ? 0 : Txt.width(g, label, size, Weight.MEDIUM);
        if (icon != null) {
            w += 10f + (w > 0 ? 5f : 0f);
        }
        return w;
    }

    private static void labelWithIcon(Gfx g, String label, Icon icon, float x, float y, float w, float h, int color, boolean bold) {
        float size = Txt.BODY;
        float tw = label == null || label.isEmpty() ? 0 : (bold ? Txt.widthBold(g, label, size) : Txt.width(g, label, size, Weight.MEDIUM));
        float iw = icon != null ? 10f : 0f;
        float gap = icon != null && tw > 0 ? 5f : 0f;
        float total = tw + iw + gap;
        float sx = x + (w - total) / 2f;
        float ty = y + (h - Txt.height(g, size)) / 2f;
        if (icon != null) {
            Icons.draw(g, icon, sx + iw / 2f, y + h / 2f, 11f, color);
        }
        if (tw > 0) {
            if (bold) {
                Txt.drawBold(g, label, sx + iw + gap, ty, size, color);
            } else {
                Txt.draw(g, label, sx + iw + gap, ty, size, color, Weight.MEDIUM);
            }
        }
    }

    /** Square icon button without a frame; fill on hover. */
    public static void icon(Ui ui, Gfx g, String id, float x, float y, float size, Icon icon, boolean active, Runnable onClick) {
        float hv = ui.hover(id);
        g.round(x, y, size, size, CHIP_R, Colors.withAlpha(Colors.BONE, 0.08f * hv + (active ? 0.07f : 0f)));
        int color = active ? Colors.BONE : Colors.lerp(Colors.DUST, Colors.BONE, hv);
        Icons.draw(g, icon, x + size / 2f, y + size / 2f, size * 0.58f, color);
        ui.click(id, x, y, size, size, onClick);
    }

    /** Window-style close: danger tint on hover. */
    public static void close(Ui ui, Gfx g, String id, float x, float y, float size, Icon icon, Runnable onClick) {
        float hv = ui.hover(id);
        g.round(x, y, size, size, CHIP_R, Colors.withAlpha(Colors.DANGER, 0.18f * hv));
        Icons.draw(g, icon, x + size / 2f, y + size / 2f, size * 0.58f, Colors.lerp(Colors.DUST, Colors.DANGER_TEXT, hv));
        ui.click(id, x, y, size, size, onClick);
    }

    // ---- segmented, tabs ------------------------------------------------------------------------

    /** Segmented control: night underlay, the active segment on surface-3 slides over (420 ms). */
    public static void segmented(Ui ui, Gfx g, String id, float x, float y, float w, float h, String[] labels, int selected,
                                 IntConsumer onSelect) {
        Controls.segmentTrack(g, x, y, w, h);
        float pad = 2f;
        float sw = (w - pad * 2) / labels.length;
        Anim slide = ui.anim(id + "#slide", () -> Anim.move(selected, 420f));
        slide.set(selected);
        float sx = x + pad + slide.get() * sw;
        Controls.segmentThumb(g, sx, y + pad, sw, h - pad * 2);
        for (int i = 0; i < labels.length; i++) {
            String sid = id + "#" + i;
            float hv = ui.hover(sid);
            float cx = x + pad + sw * i;
            int color = i == selected ? Colors.BONE : Colors.lerp(Colors.DUST, Colors.BONE, hv);
            String label = Txt.fit(g, labels[i], Txt.BODY, sw - 6, Weight.MEDIUM);
            float lw = Txt.width(g, label, Txt.BODY, Weight.MEDIUM);
            Txt.draw(g, label, cx + (sw - lw) / 2f, y + (h - Txt.height(g, Txt.BODY)) / 2f, Txt.BODY, color, Weight.MEDIUM);
            final int index = i;
            ui.click(sid, cx, y, sw, h, () -> onSelect.accept(index));
        }
    }

    /**
     * Text tabs with a sliding rectangle under the active one. Returns the total width.
     * Tab x positions are laid out from {@code x}.
     */
    public static float tabs(Ui ui, Gfx g, String id, float x, float y, float h, String[] labels, int selected,
                             IntConsumer onSelect) {
        float padX = 10f;
        float[] xs = new float[labels.length];
        float[] ws = new float[labels.length];
        float cx = x;
        for (int i = 0; i < labels.length; i++) {
            xs[i] = cx;
            ws[i] = Txt.width(g, labels[i], Txt.BODY, Weight.MEDIUM) + padX * 2;
            cx += ws[i] + 2f;
        }
        if (selected >= 0) {
            Anim ax = ui.anim(id + "#x", () -> Anim.move(xs[selected], 420f));
            Anim aw = ui.anim(id + "#w", () -> Anim.move(ws[selected], 420f));
            ax.set(xs[selected]);
            aw.set(ws[selected]);
            g.round(ax.get(), y, aw.get(), h, CHIP_R, Colors.withAlpha(Colors.BONE, 0.08f));
        }
        for (int i = 0; i < labels.length; i++) {
            String tid = id + "#" + i;
            float hv = ui.hover(tid);
            int color = i == selected ? Colors.BONE : Colors.lerp(Colors.DUST, Colors.BONE, hv);
            Txt.draw(g, labels[i], xs[i] + padX, y + (h - Txt.height(g, Txt.BODY)) / 2f, Txt.BODY, color, Weight.MEDIUM);
            final int index = i;
            ui.click(tid, xs[i], y, ws[i], h, () -> onSelect.accept(index));
        }
        return cx - x - 2f;
    }

    public static float tabsWidth(Gfx g, String[] labels) {
        float w = 0;
        for (String l : labels) {
            w += Txt.width(g, l, Txt.BODY, Weight.MEDIUM) + 22f;
        }
        return w - 2f;
    }

    // ---- toggles, sliders, swatches -------------------------------------------------------------

    public static final float SWITCH_W = 18f;
    public static final float SWITCH_H = 10f;

    /** Phase switch: the knob is a moon that waxes from new to full as it slides on (320 ms). */
    public static void toggle(Ui ui, Gfx g, String id, float x, float y, boolean on, Runnable onToggle) {
        drawSwitch(ui, g, id, x, y, on);
        ui.click(id, x - 3, y - 3, SWITCH_W + 6, SWITCH_H + 6, onToggle);
    }

    public static void drawSwitch(Ui ui, Gfx g, String id, float x, float y, boolean on) {
        Anim a = ui.anim(id + "#sw", () -> Anim.move(on ? 1f : 0f, Controls.SWITCH_MS));
        a.set(on);
        Controls.phaseSwitch(g, x, y, SWITCH_W, SWITCH_H, a.get(), ui.hover(id));
    }

    /** Slider bound to a float setting; value text on the right. */
    public static void slider(Ui ui, Gfx g, String id, float x, float y, float w, FloatSetting setting) {
        float h = 10f;
        float hv = ui.hover(id);
        Controls.slider(g, x, y + h / 2f, w, setting.fraction(), hv);
        ui.drag(id, x - 4, y - 2, w + 8, h + 4, (mx, my) -> setting.setFraction((mx - x) / w));
    }

    /** Colour swatches; returns the drawn width. */
    public static float swatches(Ui ui, Gfx g, String id, float x, float y, ColorSetting setting) {
        int[] colors = setting.swatches();
        float step = 11f;
        for (int i = 0; i < colors.length; i++) {
            float cx = x + 4.5f + step * i;
            float cy = y + 5f;
            boolean theme = colors[i] == ColorSetting.THEME;
            boolean sel = setting.get() == colors[i];
            String sid = id + "#" + i;
            float hv = ui.hover(sid);
            if (sel) {
                g.ring(cx, cy, 5.6f, g.px() * 1.5f, Colors.BONE);
            }
            if (theme) {
                // "by theme": a moon in the accent of the theme
                int accent = ThemeAccent.current();
                g.moonPhase(cx, cy, 3.6f + 0.4f * hv, 0.62f, false, accent, Colors.withAlpha(accent, 0.28f));
            } else {
                g.circle(cx, cy, 3.6f + 0.4f * hv, colors[i]);
            }
            final int c = colors[i];
            ui.click(sid, cx - 5, cy - 5, 10, 10, () -> setting.set(c));
        }
        return step * colors.length;
    }

    // ---- small pieces ---------------------------------------------------------------------------

    /** Status dot; "live" dots breathe slowly on the shared clock. */
    public static void dot(Gfx g, float cx, float cy, int color, boolean live) {
        if (live && !Motion.reduced()) {
            float t = (Motion.seconds() % 2.4f) / 2.4f;
            g.circle(cx, cy, 2.2f + 3.2f * t, Colors.withAlpha(color, 0.35f * (1f - t)));
        }
        g.circle(cx, cy, 2.2f, color);
    }

    /** Tiny caps badge on a pill. */
    public static float badge(Gfx g, float x, float y, String text, int fill, int color) {
        float w = Txt.width(g, text, Txt.SMALL) + 8f;
        float h = 9f;
        g.round(x, y, w, h, h / 2f, fill);
        Txt.draw(g, text, x + 4f, y + (h - Txt.height(g, Txt.SMALL)) / 2f, Txt.SMALL, color);
        return w;
    }

    /** Key cap chip ("Right Shift") in mono. */
    public static float keycap(Gfx g, float x, float y, String text) {
        float w = Txt.monoWidth(g, text, Txt.SMALL) + 8f;
        float h = 11f;
        g.round(x, y, w, h, 3f, Colors.withAlpha(Colors.BONE, 0.06f));
        g.stroke(x, y, w, h, 3f, g.px(), Colors.withAlpha(Colors.BONE, 0.15f));
        Txt.mono(g, text, x + 4f, y + (h - Txt.height(g, Txt.SMALL)) / 2f, Txt.SMALL, Colors.BONE);
        return w;
    }

    /** Popover surface: surface-1, strong line, rim of light and a deep soft shadow. */
    public static void popover(Gfx g, float x, float y, float w, float h) {
        g.shadow(x, y, w, h, POPOVER_R, 0f, 4f, 4f, 14f, 0x59000000);
        g.round(x, y, w, h, POPOVER_R, Colors.withAlpha(Colors.SURFACE_1, 0.96f));
        g.stroke(x, y, w, h, POPOVER_R, g.px(), Colors.LINE_STRONG);
        g.rim(x, y, w, h, POPOVER_R, ThemeAccent.current());
    }

    /** Card surface: surface-2 with the rim of light; the active card has an accent edge. */
    public static void card(Gfx g, float x, float y, float w, float h, float hover, boolean active) {
        g.panel(x, y, w, h, CARD_R, Colors.withAlpha(Colors.lerp(Colors.SURFACE_2, Colors.SURFACE_3, hover), 0.92f),
                active ? ThemeAccent.current() : Colors.lerp(Colors.LINE, Colors.LINE_STRONG, hover));
    }

    /** Thin accent progress pill (indeterminate when value < 0). */
    public static void progress(Gfx g, float x, float y, float w, float value) {
        g.round(x, y, w, 3f, 1.5f, Colors.withAlpha(Colors.BONE, 0.08f));
        if (value < 0) {
            float t = (Motion.seconds() % 1.4f) / 1.4f;
            float seg = w * 0.3f;
            float sx = x + (w + seg) * t - seg;
            float a = Math.max(x, sx), b = Math.min(x + w, sx + seg);
            if (b > a) {
                g.round(a, y, b - a, 3f, 1.5f, ThemeAccent.current());
            }
        } else {
            g.round(x, y, Math.max(3f, w * Math.min(1f, value)), 3f, 1.5f, ThemeAccent.current());
        }
    }
}
