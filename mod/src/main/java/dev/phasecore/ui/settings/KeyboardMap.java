package dev.phasecore.ui.settings;

import com.mojang.blaze3d.platform.InputConstants;
import dev.phasecore.ui.KeyLabels;
import dev.phasecore.ui.Ui;
import dev.phasecore.ui.W;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.core.ThemeAccent;
import dev.phasecore.ui.render.FontTiers.Weight;
import dev.phasecore.ui.render.Gfx;
import dev.phasecore.ui.render.Txt;
import net.minecraft.client.KeyMapping;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/**
 * A QWERTY keyboard and a mouse drawn from the key bindings: used keys are tinted with the accent,
 * keys with two or more actions are amber, hovering a key lists its actions, clicking it filters the
 * binding list below. Key codes are physical positions, so the map is the same on any layout.
 */
final class KeyboardMap implements Form.Block {
    /** One key: GLFW code, label (null: the game's key name), width in key units. */
    record Cap(int code, String label, float w) {
    }

    /** Gap before the next key, in key units. */
    private static Cap gap(float w) {
        return new Cap(Integer.MIN_VALUE, null, w);
    }

    private static Cap k(int code) {
        return new Cap(code, null, 1f);
    }

    private static Cap k(int code, String label, float w) {
        return new Cap(code, label, w);
    }

    static final Cap[][] MAIN = {
            {k(GLFW.GLFW_KEY_ESCAPE, "Esc", 1f), gap(0.5f), k(GLFW.GLFW_KEY_F1, "F1", 1f), k(GLFW.GLFW_KEY_F2, "F2", 1f),
                    k(GLFW.GLFW_KEY_F3, "F3", 1f), k(GLFW.GLFW_KEY_F4, "F4", 1f), gap(0.5f), k(GLFW.GLFW_KEY_F5, "F5", 1f),
                    k(GLFW.GLFW_KEY_F6, "F6", 1f), k(GLFW.GLFW_KEY_F7, "F7", 1f), k(GLFW.GLFW_KEY_F8, "F8", 1f), gap(0.5f),
                    k(GLFW.GLFW_KEY_F9, "F9", 1f), k(GLFW.GLFW_KEY_F10, "F10", 1f), k(GLFW.GLFW_KEY_F11, "F11", 1f),
                    k(GLFW.GLFW_KEY_F12, "F12", 1f)},
            {k(GLFW.GLFW_KEY_GRAVE_ACCENT, "`", 1f), k(GLFW.GLFW_KEY_1, "1", 1f), k(GLFW.GLFW_KEY_2, "2", 1f),
                    k(GLFW.GLFW_KEY_3, "3", 1f), k(GLFW.GLFW_KEY_4, "4", 1f), k(GLFW.GLFW_KEY_5, "5", 1f), k(GLFW.GLFW_KEY_6, "6", 1f),
                    k(GLFW.GLFW_KEY_7, "7", 1f), k(GLFW.GLFW_KEY_8, "8", 1f), k(GLFW.GLFW_KEY_9, "9", 1f), k(GLFW.GLFW_KEY_0, "0", 1f),
                    k(GLFW.GLFW_KEY_MINUS, "-", 1f), k(GLFW.GLFW_KEY_EQUAL, "=", 1f), k(GLFW.GLFW_KEY_BACKSPACE, "Backspace", 2f)},
            {k(GLFW.GLFW_KEY_TAB, "Tab", 1.5f), k(GLFW.GLFW_KEY_Q, "Q", 1f), k(GLFW.GLFW_KEY_W, "W", 1f), k(GLFW.GLFW_KEY_E, "E", 1f),
                    k(GLFW.GLFW_KEY_R, "R", 1f), k(GLFW.GLFW_KEY_T, "T", 1f), k(GLFW.GLFW_KEY_Y, "Y", 1f), k(GLFW.GLFW_KEY_U, "U", 1f),
                    k(GLFW.GLFW_KEY_I, "I", 1f), k(GLFW.GLFW_KEY_O, "O", 1f), k(GLFW.GLFW_KEY_P, "P", 1f),
                    k(GLFW.GLFW_KEY_LEFT_BRACKET, "[", 1f), k(GLFW.GLFW_KEY_RIGHT_BRACKET, "]", 1f),
                    k(GLFW.GLFW_KEY_BACKSLASH, "\\", 1.5f)},
            {k(GLFW.GLFW_KEY_CAPS_LOCK, "Caps", 1.75f), k(GLFW.GLFW_KEY_A, "A", 1f), k(GLFW.GLFW_KEY_S, "S", 1f),
                    k(GLFW.GLFW_KEY_D, "D", 1f), k(GLFW.GLFW_KEY_F, "F", 1f), k(GLFW.GLFW_KEY_G, "G", 1f), k(GLFW.GLFW_KEY_H, "H", 1f),
                    k(GLFW.GLFW_KEY_J, "J", 1f), k(GLFW.GLFW_KEY_K, "K", 1f), k(GLFW.GLFW_KEY_L, "L", 1f),
                    k(GLFW.GLFW_KEY_SEMICOLON, ";", 1f), k(GLFW.GLFW_KEY_APOSTROPHE, "'", 1f), k(GLFW.GLFW_KEY_ENTER, "Enter", 2.25f)},
            {k(GLFW.GLFW_KEY_LEFT_SHIFT, "Shift", 2.25f), k(GLFW.GLFW_KEY_Z, "Z", 1f), k(GLFW.GLFW_KEY_X, "X", 1f),
                    k(GLFW.GLFW_KEY_C, "C", 1f), k(GLFW.GLFW_KEY_V, "V", 1f), k(GLFW.GLFW_KEY_B, "B", 1f), k(GLFW.GLFW_KEY_N, "N", 1f),
                    k(GLFW.GLFW_KEY_M, "M", 1f), k(GLFW.GLFW_KEY_COMMA, ",", 1f), k(GLFW.GLFW_KEY_PERIOD, ".", 1f),
                    k(GLFW.GLFW_KEY_SLASH, "/", 1f), k(GLFW.GLFW_KEY_RIGHT_SHIFT, "Shift", 2.75f)},
            {k(GLFW.GLFW_KEY_LEFT_CONTROL, "Ctrl", 1.5f), k(GLFW.GLFW_KEY_LEFT_SUPER, "Win", 1.25f),
                    k(GLFW.GLFW_KEY_LEFT_ALT, "Alt", 1.25f), k(GLFW.GLFW_KEY_SPACE, null, 6f), k(GLFW.GLFW_KEY_RIGHT_ALT, "Alt", 1.25f),
                    k(GLFW.GLFW_KEY_MENU, "Menu", 1.25f), k(GLFW.GLFW_KEY_RIGHT_CONTROL, "Ctrl", 2.5f)}
    };

    /** Navigation cluster to the right: three rows on top, arrows at the bottom. */
    static final Cap[][] NAV = {
            {k(GLFW.GLFW_KEY_PRINT_SCREEN, "PrtSc", 1f), k(GLFW.GLFW_KEY_SCROLL_LOCK, "ScrLk", 1f), k(GLFW.GLFW_KEY_PAUSE, "Pause", 1f)},
            {k(GLFW.GLFW_KEY_INSERT, "Ins", 1f), k(GLFW.GLFW_KEY_HOME, "Home", 1f), k(GLFW.GLFW_KEY_PAGE_UP, "PgUp", 1f)},
            {k(GLFW.GLFW_KEY_DELETE, "Del", 1f), k(GLFW.GLFW_KEY_END, "End", 1f), k(GLFW.GLFW_KEY_PAGE_DOWN, "PgDn", 1f)},
            {},
            {gap(1f), k(GLFW.GLFW_KEY_UP, "↑", 1f)},
            {k(GLFW.GLFW_KEY_LEFT, "‹", 1f), k(GLFW.GLFW_KEY_DOWN, "↓", 1f), k(GLFW.GLFW_KEY_RIGHT, "›", 1f)}
    };

    /** Main block width in key units (every MAIN row adds up to it). */
    static final float MAIN_U = 15f;
    private static final float NAV_GAP_U = 0.5f;
    private static final float NAV_U = 3f;
    private static final float MOUSE_GAP_U = 0.75f;
    private static final float MOUSE_U = 3.6f;
    private static final float MOUSE_U_COMPACT = 2.6f;
    /** Below this key unit the map switches to its compact form. */
    private static final float COMPACT_BELOW = 21f;
    private static final float ROWS = 6f;
    private static final float ROW_GAP_U = 0.1f;

    private final SettingsScreen s;

    KeyboardMap(SettingsScreen s) {
        this.s = s;
    }

    static float rowUnits(Cap[] row) {
        float u = 0;
        for (Cap c : row) {
            u += c.w;
        }
        return u;
    }

    /** Size of one key unit for a block width. */
    private static float unit(float w, boolean compact) {
        float total = MAIN_U + NAV_GAP_U + NAV_U + MOUSE_GAP_U + (compact ? MOUSE_U_COMPACT : MOUSE_U);
        return Math.max(15f, Math.min(26f, (w - 24f) / total));
    }

    /**
     * Narrow blocks drop the rarely bound PrtSc, ScrLk and Pause row and get a slimmer mouse, so the
     * remaining keys keep room for their names.
     */
    private static boolean compact(float w) {
        return unit(w, false) < COMPACT_BELOW;
    }

    private static float unit(float w) {
        return unit(w, compact(w));
    }

    @Override
    public float height(Gfx g, float w) {
        float u = unit(w);
        return 24f + u * ROWS + u * ROW_GAP_U * (ROWS - 1) + 22f + Form.SECTION_GAP;
    }

    @Override
    public void render(Gfx g, Ui ui, float x, float y, float w) {
        boolean compact = compact(w);
        float u = unit(w);
        float mouseU = compact ? MOUSE_U_COMPACT : MOUSE_U;
        float total = (MAIN_U + NAV_GAP_U + NAV_U + MOUSE_GAP_U + mouseU) * u;
        float h = height(g, w) - Form.SECTION_GAP;
        g.panel(x, y, w, h, Form.CARD_R, Colors.withAlpha(Colors.SURFACE_2, 0.85f), Colors.LINE);
        float ox = x + (w - total) / 2f;
        float oy = y + 12f;
        float rowStep = u + u * ROW_GAP_U;
        float text = compact ? 0.7f : Txt.SMALL;

        List<Runnable> tooltip = new ArrayList<>(1);
        for (int r = 0; r < MAIN.length; r++) {
            float cx = ox;
            // the function row stands a little apart
            float ry = oy + r * rowStep + (r == 0 ? 0f : u * 0.15f);
            for (Cap c : MAIN[r]) {
                if (c.code != Integer.MIN_VALUE) {
                    key(g, ui, InputConstants.Type.KEYSYM.getOrCreate(c.code), c.label, cx, ry, c.w * u, u, text, tooltip);
                }
                cx += c.w * u;
            }
        }
        float nx = ox + (MAIN_U + NAV_GAP_U) * u;
        for (int r = compact ? 1 : 0; r < NAV.length; r++) {
            float cx = nx;
            float ry = oy + r * rowStep + (r == 0 ? 0f : u * 0.15f);
            for (Cap c : NAV[r]) {
                if (c.code != Integer.MIN_VALUE) {
                    // one-unit keys with four-letter names (Home, PgUp) get a size smaller in the compact map
                    key(g, ui, InputConstants.Type.KEYSYM.getOrCreate(c.code), c.label, cx, ry, u, u, compact ? 0.62f : text, tooltip);
                }
                cx += c.w * u;
            }
        }
        mouse(g, ui, ox + (MAIN_U + NAV_GAP_U + NAV_U + MOUSE_GAP_U) * u, oy + u * 0.15f, mouseU * u,
                rowStep * (ROWS - 1) + u - u * 0.15f, tooltip);

        // legend
        float ly = y + h - 18f;
        float lx = x + 14f;
        lx = legend(g, lx, ly, Colors.withAlpha(ThemeAccent.current(), 0.30f), ThemeAccent.current(), Txt.tr("phase-core.settings.controls.legend_used"));
        lx = legend(g, lx, ly, Colors.withAlpha(Colors.CORAL, 0.22f), Colors.CORAL, Txt.tr("phase-core.settings.controls.legend_conflict"));
        lx = legend(g, lx, ly, 0x0DEDE9E1, Colors.LINE_STRONG, Txt.tr("phase-core.settings.controls.legend_free"));
        String hint = Txt.tr("phase-core.settings.controls.map_hint");
        float room = x + w - 14f - lx - 8f;
        if (room > 60f) {
            Txt.drawRight(g, Txt.fit(g, hint, Txt.SMALL, room), x + w - 14f, ly + 1f, Txt.SMALL, Colors.DUST);
        }
        if (!tooltip.isEmpty()) {
            s.overlay(tooltip.get(0));
        }
    }

    private static float legend(Gfx g, float x, float y, int fill, int edge, String text) {
        g.round(x, y, 9f, 9f, 2.5f, fill);
        g.stroke(x, y, 9f, 9f, 2.5f, g.px(), edge);
        Txt.draw(g, text, x + 14f, y + (9f - Txt.height(g, Txt.SMALL)) / 2f, Txt.SMALL, Colors.DUST);
        return x + 14f + Txt.width(g, text, Txt.SMALL) + 16f;
    }

    /** Colours of a key by how many bindings it has. */
    private int[] look(String id, boolean hover, boolean selected) {
        BindConflicts c = s.conflicts();
        int fill;
        int edge;
        int text;
        if (c.conflict(id)) {
            fill = Colors.withAlpha(Colors.CORAL, hover ? 0.30f : 0.20f);
            edge = Colors.CORAL;
            text = Colors.BONE;
        } else if (c.used(id)) {
            fill = Colors.withAlpha(ThemeAccent.current(), hover ? 0.42f : 0.28f);
            edge = Colors.withAlpha(ThemeAccent.current(), 0.9f);
            text = Colors.BONE;
        } else {
            fill = Colors.withAlpha(Colors.BONE, hover ? 0.08f : 0.04f);
            edge = hover ? Colors.LINE_STRONG : Colors.LINE;
            text = Colors.ASH;
        }
        if (selected) {
            edge = Colors.BONE;
        }
        return new int[]{fill, edge, text};
    }

    private void key(Gfx g, Ui ui, InputConstants.Key key, String label, float x, float y, float w, float h, float size,
                     List<Runnable> tooltip) {
        String id = key.getName();
        String hid = "kb#" + id;
        float pad = Math.max(1f, h * 0.06f);
        float kx = x + pad;
        float ky = y + pad;
        float kw = w - pad * 2f;
        float kh = h - pad * 2f;
        boolean hover = ui.isHot(hid);
        boolean selected = id.equals(s.keyFilter());
        int[] c = look(id, hover, selected);
        g.round(kx, ky, kw, kh, 3f, c[0]);
        g.stroke(kx, ky, kw, kh, 3f, selected ? g.px() * 1.5f : g.px(), c[1]);
        String text = label != null ? label : KeyLabels.of(key);
        String fitted = Txt.fit(g, text, size, kw - 2f, Weight.MEDIUM);
        float tw = Txt.width(g, fitted, size, Weight.MEDIUM);
        Txt.draw(g, fitted, kx + (kw - tw) / 2f, ky + (kh - Txt.height(g, size)) / 2f, size, c[2], Weight.MEDIUM);
        ui.click(hid, kx, ky, kw, kh, () -> s.setKeyFilter(s.conflicts().used(id) ? id : null));
        if (hover) {
            tooltip.add(() -> tip(g, key, text, kx + kw / 2f, ky));
        }
    }

    /** A mouse seen from above: two buttons with the wheel between them, side buttons on the left flank. */
    private void mouse(Gfx g, Ui ui, float x, float y, float w, float h, List<Runnable> tooltip) {
        float bw = Math.min(w, h * 0.6f);
        float bx = x + (w - bw) / 2f;
        float r = Math.min(bw * 0.42f, 22f);
        g.round(bx, y, bw, h, r, 0x08EDE9E1);
        g.stroke(bx, y, bw, h, r, g.px(), Colors.LINE_STRONG);
        float in = 3f;
        float wheelW = Math.max(5f, bw * 0.13f);
        float bh = h * 0.40f;
        float half = (bw - in * 2f - wheelW - 4f) / 2f;
        float br = Math.min(r - in, 10f);
        button(g, ui, InputConstants.Type.MOUSE.getOrCreate(GLFW.GLFW_MOUSE_BUTTON_LEFT), "L", bx + in, y + in, half, bh, br, tooltip);
        button(g, ui, InputConstants.Type.MOUSE.getOrCreate(GLFW.GLFW_MOUSE_BUTTON_RIGHT), "R", bx + bw - in - half, y + in, half, bh, br,
                tooltip);
        button(g, ui, InputConstants.Type.MOUSE.getOrCreate(GLFW.GLFW_MOUSE_BUTTON_MIDDLE), "", bx + (bw - wheelW) / 2f, y + in + bh * 0.18f,
                wheelW, bh * 0.5f, wheelW / 2f, tooltip);
        g.hline(bx + in, y + in + bh + 3f, bw - in * 2f, Colors.LINE);
        float sw = Math.max(6f, bw * 0.16f);
        float sh = h * 0.12f;
        float sy = y + in + bh + 10f;
        button(g, ui, InputConstants.Type.MOUSE.getOrCreate(GLFW.GLFW_MOUSE_BUTTON_5), "5", bx - sw * 0.6f, sy, sw, sh, 2.5f, tooltip);
        button(g, ui, InputConstants.Type.MOUSE.getOrCreate(GLFW.GLFW_MOUSE_BUTTON_4), "4", bx - sw * 0.6f, sy + sh + 3f, sw, sh, 2.5f,
                tooltip);
        Txt.drawCenter(g, Txt.tr("phase-core.settings.controls.mouse"), bx + bw / 2f, y + h - 16f, Txt.SMALL, Colors.ASH);
    }

    private void button(Gfx g, Ui ui, InputConstants.Key key, String label, float x, float y, float w, float h, float r,
                        List<Runnable> tooltip) {
        String id = key.getName();
        String hid = "kb#" + id;
        boolean hover = ui.isHot(hid);
        boolean selected = id.equals(s.keyFilter());
        int[] c = look(id, hover, selected);
        float rr = Math.min(r, Math.min(w, h) / 2f);
        g.round(x, y, w, h, rr, c[0]);
        g.stroke(x, y, w, h, rr, selected ? g.px() * 1.5f : g.px(), c[1]);
        if (!label.isEmpty() && h > 10f) {
            Txt.drawCenter(g, label, x + w / 2f, y + (h - Txt.height(g, Txt.SMALL)) / 2f, Txt.SMALL, c[2]);
        }
        ui.click(hid, x, y, w, h, () -> s.setKeyFilter(s.conflicts().used(id) ? id : null));
        if (hover) {
            tooltip.add(() -> tip(g, key, KeyLabels.of(key), x + w / 2f, y));
        }
    }

    /** Hover card above a key: its name and the actions bound to it. */
    private void tip(Gfx g, InputConstants.Key key, String name, float cx, float top) {
        List<KeyMapping> on = s.conflicts().on(key.getName());
        List<String> lines = new ArrayList<>();
        for (KeyMapping b : on) {
            lines.add(Component.translatable(b.getName()).getString());
        }
        String head = name;
        String sub = on.isEmpty() ? Txt.tr("phase-core.settings.controls.key_free")
                : on.size() > 1 ? Txt.tr("phase-core.settings.controls.key_conflict", on.size()) : null;
        float w = Txt.width(g, head, Txt.BODY, Weight.SEMIBOLD);
        if (sub != null) {
            w = Math.max(w, Txt.width(g, sub, Txt.SMALL));
        }
        for (String l : lines) {
            w = Math.max(w, Txt.width(g, l, Txt.SMALL) + 10f);
        }
        w = Math.min(220f, w + 20f);
        float h = 22f + (sub != null ? 12f : 0f) + lines.size() * 12f;
        float x = cx - w / 2f;
        float y = top - h - 6f;
        if (y < 4f) {
            y = top + 30f;
        }
        g.shadow(x, y, w, h, 8f, 0f, 3f, 3f, 10f, 0x59000000);
        g.round(x, y, w, h, 8f, Colors.withAlpha(Colors.SURFACE_1, 0.96f));
        g.stroke(x, y, w, h, 8f, g.px(), Colors.LINE_STRONG);
        Txt.draw(g, Txt.fit(g, head, Txt.BODY, w - 20f, Weight.SEMIBOLD), x + 10f, y + 9f, Txt.BODY, Colors.BONE, Weight.SEMIBOLD);
        float ly = y + 22f;
        if (sub != null) {
            Txt.draw(g, sub, x + 10f, ly, Txt.SMALL, on.size() > 1 ? Colors.CORAL : Colors.ASH);
            ly += 12f;
        }
        for (String l : lines) {
            g.circle(x + 12f, ly + Txt.height(g, Txt.SMALL) / 2f, 1.4f, on.size() > 1 ? Colors.CORAL : ThemeAccent.current());
            Txt.draw(g, Txt.fit(g, l, Txt.SMALL, w - 30f), x + 18f, ly, Txt.SMALL, Colors.DUST);
            ly += 12f;
        }
    }
}
