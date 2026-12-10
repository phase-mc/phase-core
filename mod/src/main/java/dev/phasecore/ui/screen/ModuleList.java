package dev.phasecore.ui.screen;

import dev.phasecore.module.Module;
import dev.phasecore.module.ModuleCategory;
import dev.phasecore.module.setting.Setting;
import dev.phasecore.ui.Ui;
import dev.phasecore.ui.core.Anim;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.core.ThemeAccent;
import dev.phasecore.ui.render.Controls;
import dev.phasecore.ui.render.FontTiers.Weight;
import dev.phasecore.ui.render.Gfx;
import dev.phasecore.ui.render.Icons;
import dev.phasecore.ui.render.Icons.Icon;
import dev.phasecore.ui.render.Txt;

import java.util.ArrayList;
import java.util.List;

/**
 * The tiles in the middle of the Pult, two to a row: name, a line about the module and the phase switch. The
 * selected tile has a thin accent frame; a tile the server limits shows the lock and why, and its switch stays off.
 * In search results the tiles come in groups with the category above each group. Arrows move the selection,
 * the wheel scrolls.
 */
final class ModuleList {
    static final float SWITCH_W = 24f;
    static final float SWITCH_H = 13f;
    private static final float GAP = 6f;
    private static final float HEAD_H = 18f;
    private static final float NAME = 1.07f;
    private static final float NAME_TIGHT = 0.95f;

    /** What the tiles ask of the Pult. */
    interface Host {
        void select(Tile tile);

        void toggle(Tile tile);

        /** Short value on a System tile (the accent, the scale), or null. */
        String pageValue(SystemPage page);
    }

    /** One tile (a module, a System page) or a group heading in search results. */
    static final class Tile {
        final Module module;
        final SystemPage page;
        /** The setting a search found, shown on the tile; null otherwise. */
        final Setting<?> setting;
        /** Set on headings only. */
        final ModuleCategory heading;
        final String id;
        final String switchId;
        private String name = "";
        private String desc = "";
        private String fitName = "";
        private float nameSize = NAME;
        private List<String> descLines = List.of();
        private int epoch = -1;
        private float fitW = -1f;
        private float descW = -1f;
        private boolean held;
        private Runnable onSelect;
        private Runnable onToggle;
        float x;
        float y;
        int row;
        int col;

        private Tile(Module module, SystemPage page, Setting<?> setting, ModuleCategory heading) {
            this.module = module;
            this.page = page;
            this.setting = setting;
            this.heading = heading;
            String key = module != null ? module.id() + (setting != null ? "." + setting.id() : "") : page != null ? page.id : "head." + heading.id();
            this.id = "tile#" + key;
            this.switchId = id + "#sw";
        }

        static Tile of(Module module) {
            return new Tile(module, null, null, null);
        }

        static Tile found(Module module, Setting<?> setting) {
            return new Tile(module, null, setting, null);
        }

        static Tile of(SystemPage page) {
            return new Tile(null, page, null, null);
        }

        static Tile heading(ModuleCategory category) {
            return new Tile(null, null, null, category);
        }

        boolean selectable() {
            return heading == null;
        }

        boolean sameAs(Tile other) {
            return other != null && module == other.module && page == other.page && heading == other.heading;
        }

        /** Translated texts, once per language and per change of the server block. */
        private void refresh() {
            boolean blocked = module != null && module.blocked() != null;
            if (epoch == Txt.epoch() && held == blocked) {
                return;
            }
            epoch = Txt.epoch();
            held = blocked;
            fitW = -1f;
            descW = -1f;
            if (heading != null) {
                name = Txt.tr(heading.translationKey());
                desc = "";
            } else if (module != null) {
                name = Txt.tr(module.nameKey());
                desc = blocked ? Txt.tr(module.blocked().translationKey())
                        : setting != null ? Txt.tr("phase-core.pult.found_setting", Txt.tr(setting.nameKey()))
                        : Txt.tr(module.descKey());
            } else {
                name = Txt.tr(page.nameKey());
                desc = Txt.tr(page.descKey());
            }
        }
    }

    private final List<Tile> tiles = new ArrayList<>();
    private final List<Tile> items = new ArrayList<>();
    private int selected;
    private float scroll;
    private final Anim scrollAnim = Anim.move(0f, 220f);
    private float maxScroll;
    private float laidW = -1f;
    private float tileH;
    private float content;
    private boolean revealSelected;

    void setTiles(List<Tile> next, Tile keep) {
        tiles.clear();
        tiles.addAll(next);
        items.clear();
        for (Tile t : tiles) {
            if (t.selectable()) {
                items.add(t);
            }
        }
        selected = 0;
        if (keep != null) {
            for (int i = 0; i < items.size(); i++) {
                if (items.get(i).sameAs(keep)) {
                    selected = i;
                    break;
                }
            }
        }
        laidW = -1f;
        scroll = 0f;
        scrollAnim.snap(0f);
        revealSelected = true;
    }

    boolean isEmpty() {
        return items.isEmpty();
    }

    int size() {
        return items.size();
    }

    Tile selected() {
        return items.isEmpty() ? null : items.get(Math.min(selected, items.size() - 1));
    }

    void select(Tile tile) {
        int i = items.indexOf(tile);
        if (i >= 0) {
            selected = i;
        }
    }

    /** Keyboard: left and right step through the tiles, up and down go to the row above or below. */
    boolean move(int dx, int dy) {
        if (items.isEmpty()) {
            return false;
        }
        Tile cur = selected();
        int next = selected;
        if (dx != 0) {
            next = Math.max(0, Math.min(items.size() - 1, selected + dx));
        } else if (dy != 0) {
            int best = -1;
            int bestRow = dy > 0 ? Integer.MAX_VALUE : Integer.MIN_VALUE;
            for (int i = 0; i < items.size(); i++) {
                Tile t = items.get(i);
                boolean beyond = dy > 0 ? t.row > cur.row : t.row < cur.row;
                if (!beyond) {
                    continue;
                }
                boolean nearer = dy > 0 ? t.row < bestRow : t.row > bestRow;
                if (nearer || t.row == bestRow && t.col <= cur.col) {
                    bestRow = t.row;
                    best = i;
                }
            }
            if (best >= 0) {
                next = best;
            }
        }
        if (next == selected) {
            return false;
        }
        selected = next;
        revealSelected = true;
        return true;
    }

    private void layout(float w) {
        float colW = (w - GAP) / 2f;
        float y = 0f;
        int row = 0;
        int col = 0;
        boolean open = false;
        for (Tile t : tiles) {
            if (t.heading != null) {
                if (open) {
                    y += tileH + GAP;
                    row++;
                    open = false;
                }
                col = 0;
                t.x = 0f;
                t.y = y + (y > 0 ? 4f : 0f);
                y = t.y + HEAD_H;
                continue;
            }
            t.x = col * (colW + GAP);
            t.y = y;
            t.row = row;
            t.col = col;
            open = true;
            if (++col == 2) {
                col = 0;
                y += tileH + GAP;
                row++;
                open = false;
            }
        }
        content = open ? y + tileH : Math.max(0f, y - GAP);
        laidW = w;
    }

    /**
     * @param focus the keyboard is in the tiles (draws the focus ring on the selected one)
     * @param shiftY current vertical offset of the window, for the clip
     */
    void render(Ui ui, Gfx g, float x, float y, float w, float h, float tileHeight, boolean focus, float toGui, float shiftY,
                Host host) {
        if (Math.abs(tileHeight - tileH) > 0.01f) {
            tileH = tileHeight;
            laidW = -1f;
        }
        if (Math.abs(laidW - w) > 0.01f) {
            layout(w);
        }
        maxScroll = Math.max(0f, content - h);
        Tile sel = selected();
        if (revealSelected && sel != null) {
            revealSelected = false;
            float top = sel.y;
            if (tiles.indexOf(sel) > 0 && tiles.get(tiles.indexOf(sel) - 1).heading != null) {
                top -= HEAD_H;
            }
            if (top < scroll) {
                scroll = top;
            } else if (sel.y + tileH > scroll + h) {
                scroll = sel.y + tileH - h;
            }
        }
        scroll = Math.max(0f, Math.min(maxScroll, scroll));
        scrollAnim.set(scroll);
        ui.scroll("tiles#scroll", x, y, w, h, amount -> {
            if (maxScroll <= 0f) {
                return false;
            }
            scroll = Math.max(0f, Math.min(maxScroll, scroll - amount * 30f));
            return true;
        });
        if (items.isEmpty()) {
            Icons.draw(g, Icon.SEARCH, x + w / 2f, y + 40f, 16f, Colors.ASH);
            Txt.drawCenter(g, Txt.tr("phase-core.clickgui.nothing"), x + w / 2f, y + 56f, Txt.BODY, Colors.DUST);
            Txt.drawCenter(g, Txt.tr("phase-core.pult.nothing_hint"), x + w / 2f, y + 70f, Txt.SMALL, Colors.ASH);
            return;
        }
        float sy = g.snap(scrollAnim.get());
        boolean clip = maxScroll > 0f;
        if (clip) {
            g.scissor(x - 3f, y, w + 6f, h, toGui, 0f, shiftY);
        }
        float colW = (w - GAP) / 2f;
        for (Tile t : tiles) {
            float ty = y + t.y - sy;
            if (t.heading != null) {
                if (ty + HEAD_H >= y && ty <= y + h) {
                    t.refresh();
                    Icons.draw(g, SpaceSwitch.icon(t.heading), x + 5f, ty + 7f, 8.5f, Colors.ASH);
                    Txt.draw(g, t.name, x + 13f, ty + 7f - Txt.height(g, Txt.SMALL) / 2f, Txt.SMALL, Colors.ASH, Weight.MEDIUM);
                }
                continue;
            }
            if (ty + tileH < y || ty > y + h) {
                continue;
            }
            tile(ui, g, t, x + t.x, ty, colW, t == sel, focus && t == sel, y, h, host);
        }
        if (clip) {
            g.endScissor();
            float barX = x + w + 4f;
            float bar = Math.max(18f, h * h / content);
            float by = y + (h - bar) * (sy / maxScroll);
            g.round(barX, by, 2f, bar, 1f, Colors.withAlpha(Colors.BONE, 0.16f));
        }
    }

    private void tile(Ui ui, Gfx g, Tile t, float x, float y, float w, boolean sel, boolean focus, float clipY, float clipH,
                      Host host) {
        t.refresh();
        float hv = ui.hover(t.id);
        int accent = ThemeAccent.current();
        float r = 7f;
        g.round(x, y, w, tileH, r, Colors.withAlpha(Colors.BONE, sel ? 0.07f : 0.035f + 0.025f * hv));
        if (sel) {
            g.stroke(x, y, w, tileH, r, g.px(), Colors.withAlpha(accent, 0.55f));
        }
        if (focus) {
            g.stroke(x - 2f, y - 2f, w + 4f, tileH + 4f, r + 2f, g.px(), Colors.withAlpha(accent, 0.45f));
        }
        float pad = 10f;
        float right = x + w - pad;
        String value = null;
        float valueW = 0f;
        if (t.module != null) {
            right -= SWITCH_W + 8f;
        } else if (t.page != null) {
            value = host.pageValue(t.page);
            if (value != null) {
                valueW = Math.min(w * 0.42f, Txt.width(g, value, Txt.SMALL, Weight.MEDIUM));
                right -= valueW + 8f;
            }
        }
        float textW = right - (x + pad);
        if (Math.abs(t.fitW - textW) > 0.01f) {
            t.fitW = textW;
            // a long name gets a little smaller before it loses its end
            t.nameSize = Txt.width(g, t.name, NAME, Weight.SEMIBOLD) <= textW ? NAME : NAME_TIGHT;
            t.fitName = Txt.fit(g, t.name, t.nameSize, textW, Weight.SEMIBOLD);
        }
        // the description runs under the switch too and takes a second line when it needs one
        float descW = w - pad * 2f - (t.held ? 11f : 0f);
        if (Math.abs(t.descW - descW) > 0.01f) {
            t.descW = descW;
            t.descLines = Txt.wrap(g, t.desc, Txt.SMALL, descW, 2);
        }
        float top = y + Math.min(9.5f, tileH * 0.19f);
        Txt.draw(g, t.fitName, x + pad, top + (Txt.height(g, NAME) - Txt.height(g, t.nameSize)), t.nameSize, Colors.BONE,
                Weight.SEMIBOLD);
        float lh = Txt.height(g, Txt.SMALL);
        float dy = top + Txt.height(g, NAME) + 5f;
        float dx = x + pad;
        if (t.held) {
            Icons.draw(g, Icon.LOCK, dx + 4f, dy + lh / 2f, 8.5f, Colors.DANGER_TEXT);
            dx += 11f;
        }
        List<String> lines = t.descLines;
        for (int i = 0; i < lines.size(); i++) {
            Txt.draw(g, lines.get(i), dx, dy, Txt.SMALL, t.held ? Colors.DANGER_TEXT : Colors.DUST);
            dy += lh + 3f;
        }
        float visTop = Math.max(y, clipY);
        float visBottom = Math.min(y + tileH, clipY + clipH);
        if (t.onSelect == null) {
            t.onSelect = () -> host.select(t);
            t.onToggle = () -> host.toggle(t);
        }
        if (visBottom > visTop) {
            ui.click(t.id, x, visTop, w, visBottom - visTop, t.onSelect);
        }
        if (t.module != null) {
            float sx = x + w - pad - SWITCH_W;
            float sy = top - 2f;
            boolean on = t.module.isActive();
            Anim a = ui.anim(t.switchId, () -> Anim.move(on ? 1f : 0f, Controls.SWITCH_MS));
            a.set(on);
            float shv = ui.hover(t.switchId);
            g.pushAlpha(t.held ? 0.45f : 1f);
            Controls.phaseSwitch(g, sx, sy, SWITCH_W, SWITCH_H, a.get(), shv);
            g.popAlpha();
            if (sy >= clipY && sy + SWITCH_H <= clipY + clipH) {
                ui.click(t.switchId, sx - 4f, sy - 4f, SWITCH_W + 8f, SWITCH_H + 8f, t.onToggle);
            }
        } else if (value != null) {
            String v = valueW < Txt.width(g, value, Txt.SMALL, Weight.MEDIUM) ? Txt.fit(g, value, Txt.SMALL, valueW, Weight.MEDIUM) : value;
            Txt.draw(g, v, x + w - pad - valueW, top + (Txt.height(g, NAME) - Txt.height(g, Txt.SMALL)) / 2f, Txt.SMALL,
                    Colors.DUST, Weight.MEDIUM);
        }
    }
}
