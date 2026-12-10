package dev.phasecore.ui.settings;

import dev.phasecore.ui.KeyLabels;
import dev.phasecore.ui.Ui;
import dev.phasecore.ui.W;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.core.ThemeAccent;
import dev.phasecore.ui.render.Controls;
import dev.phasecore.ui.render.FontTiers.Family;
import dev.phasecore.ui.render.FontTiers.Weight;
import dev.phasecore.ui.render.Gfx;
import dev.phasecore.ui.render.Icons;
import dev.phasecore.ui.render.Icons.Icon;
import dev.phasecore.ui.render.Txt;
import net.minecraft.client.option.KeyBinding;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleFunction;
import java.util.function.DoubleSupplier;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;

/**
 * One page of settings, rebuilt every frame: titled sections with a card of rows (two columns when
 * there is room) or a custom block. Rows know their label and context, so the same pages feed search.
 */
public final class Form {
    static final float ROW_H = 22f;
    static final float SLIDER_H = 33f;
    /** Line height of a hint under a row; hints wrap to {@link #HINT_LINES} lines and are never cut short. */
    static final float HINT_LINE = 11f;
    static final int HINT_LINES = 2;
    static final float CARD_PAD = 12f;
    /** Cards: 14 launcher px. */
    static final float CARD_R = 7f;
    static final float COL_GAP = 28f;
    static final float ROW_GAP = 4f;
    static final float TITLE_H = 16f;
    static final float SECTION_GAP = 18f;
    /** Below this content width a card has one column. */
    static final float TWO_COLUMNS = 500f;

    /** A custom part of a page (keyboard, player, pack lists). */
    public interface Block {
        float height(Gfx g, float w);

        void render(Gfx g, Ui ui, float x, float y, float w);
    }

    public abstract static class Row {
        final String key;
        final String label;
        String hint;
        String context = "";

        Row(String key, String label) {
            this.key = key;
            this.label = label;
        }

        public Row hint(String value) {
            hint = value;
            return this;
        }

        /** Extra words search should find the row by (key names, synonyms). */
        public Row context(String value) {
            context = value == null ? "" : value;
            return this;
        }

        /** Wrapped hint lines for the last measured width. */
        List<String> lines = List.of();

        /** Wraps the hint for a column width; called before the card is laid out. */
        void measure(Gfx g, float w) {
            lines = hint == null || hint.isBlank() ? List.of() : Txt.wrap(g, hint, Txt.SMALL, w, HINT_LINES);
        }

        float hintHeight() {
            return lines.isEmpty() ? 0f : lines.size() * HINT_LINE + 4f;
        }

        float height() {
            return ROW_H + hintHeight();
        }

        abstract void render(SettingsScreen s, Gfx g, Ui ui, float x, float y, float w);

        /**
         * Label on the control line (the top {@link #ROW_H} of the row) and the hint under it across the
         * whole row width, so a control never squeezes its explanation. Returns the y of the label.
         */
        float label(Gfx g, float x, float y, float w, float h, float rightW) {
            float cap = Txt.height(g, Txt.BODY);
            float ly = y + (ROW_H - cap) / 2f;
            Txt.draw(g, Txt.fit(g, label, Txt.BODY, w - rightW - 10f), x, ly, Txt.BODY, Colors.BONE);
            hintLines(g, x, y + ROW_H - 2f);
            return ly;
        }

        void hintLines(Gfx g, float x, float top) {
            float hy = top;
            for (String line : lines) {
                Txt.draw(g, line, x, hy, Txt.SMALL, Colors.DUST);
                hy += HINT_LINE;
            }
        }
    }

    public static final class Section {
        final String title;
        final List<Row> rows = new ArrayList<>();
        Block block;
        boolean single;
        /** Search results: a link to the page the rows come from. */
        String openLabel;
        Runnable open;

        Section(String title) {
            this.title = title;
        }
    }

    final Page page;
    final int tab;
    final String crumb;
    final List<Section> sections = new ArrayList<>();
    private Block aside;
    private float asideShare;
    private Section current;

    Form(Page page, int tab, String crumb) {
        this.page = page;
        this.tab = tab;
        this.crumb = crumb;
    }

    // ---- building -------------------------------------------------------------------------------

    public Form section(String title) {
        current = new Section(title);
        sections.add(current);
        return this;
    }

    /** The rows of the current section stay in one column. */
    public Form single() {
        section().single = true;
        return this;
    }

    private Section section() {
        if (current == null) {
            section(null);
        }
        return current;
    }

    public Form block(Block block) {
        Section s = new Section(null);
        s.block = block;
        sections.add(s);
        current = null;
        return this;
    }

    public Form titledBlock(String title, Block block) {
        Section s = new Section(title);
        s.block = block;
        sections.add(s);
        current = null;
        return this;
    }

    /** A block on the left of the whole page (the player on the skin page); sections flow on the right. */
    public Form aside(Block block, float share) {
        aside = block;
        asideShare = share;
        return this;
    }

    public <R extends Row> R add(R row) {
        section().rows.add(row);
        return row;
    }

    public Row toggle(String key, String label, BooleanSupplier get, Consumer<Boolean> set) {
        return add(new Toggle(key, label, get, set));
    }

    public Row slider(String key, String label, double min, double max, double step, DoubleSupplier get, DoubleConsumer set,
                      DoubleFunction<String> format, boolean live) {
        return add(new Slider(key, label, min, max, step, get, set, format, live));
    }

    public Row choice(String key, String label, String[] options, IntSupplier get, IntConsumer set) {
        return add(new Choice(key, label, options, get, set));
    }

    public Row bind(String key, String label, KeyBinding binding) {
        return add(new Bind(key, label, binding));
    }

    public Row button(String key, String label, String action, Icon icon, Runnable run) {
        return add(new Button(key, label, action, icon, run));
    }

    /** Every row with its section title, for search. */
    void rows(java.util.function.BiConsumer<Section, Row> out) {
        for (Section s : sections) {
            for (Row r : s.rows) {
                out.accept(s, r);
            }
        }
    }

    boolean empty() {
        for (Section s : sections) {
            if (s.block != null || !s.rows.isEmpty()) {
                return false;
            }
        }
        return aside == null;
    }

    // ---- layout and drawing ---------------------------------------------------------------------

    /** Draws the page from y; returns its height. Parts outside [viewTop, viewBottom] are measured only. */
    float render(SettingsScreen s, Gfx g, Ui ui, float x, float y, float w, float viewTop, float viewBottom) {
        if (aside != null) {
            float aw = Math.round(w * asideShare);
            float gap = 20f;
            float sh = renderSections(s, g, ui, x + aw + gap, y, w - aw - gap, viewTop, viewBottom, true);
            float ah = Math.max(aside.height(g, aw), sh - SECTION_GAP);
            aside.render(g, ui, x, y, aw);
            return Math.max(ah + SECTION_GAP, sh);
        }
        return renderSections(s, g, ui, x, y, w, viewTop, viewBottom, false);
    }

    private float renderSections(SettingsScreen s, Gfx g, Ui ui, float x, float y, float w, float viewTop, float viewBottom,
                                 boolean narrow) {
        float cy = y;
        for (Section sec : sections) {
            if (sec.title != null) {
                if (cy + TITLE_H >= viewTop && cy <= viewBottom) {
                    Txt.draw(g, Txt.fit(g, sec.title, Txt.SMALL, w - 90f, Weight.SEMIBOLD), x, cy + 2f, Txt.SMALL,
                            Colors.DUST, Weight.SEMIBOLD);
                    if (sec.open != null) {
                        String lbl = sec.openLabel + " ›";
                        float lw = Txt.width(g, lbl, Txt.SMALL) + 12f;
                        String id = "open#" + sec.title;
                        float hv = ui.hover(id);
                        g.round(x + w - lw, cy - 3f, lw, 14f, W.CHIP_R, Colors.withAlpha(Colors.BONE, 0.07f * hv));
                        Txt.draw(g, lbl, x + w - lw + 6f, cy + 2f, Txt.SMALL, Colors.lerp(Colors.ASH, Colors.BONE, hv));
                        ui.click(id, x + w - lw, cy - 3f, lw, 14f, sec.open);
                    }
                }
                cy += TITLE_H;
            }
            if (sec.block != null) {
                float bh = sec.block.height(g, w);
                if (cy + bh >= viewTop && cy <= viewBottom) {
                    sec.block.render(g, ui, x, cy, w);
                }
                // blocks include the gap below them in their height
                cy += bh;
                continue;
            }
            if (sec.rows.isEmpty()) {
                continue;
            }
            boolean two = !sec.single && !narrow && w >= TWO_COLUMNS && sec.rows.size() > 1;
            float inner = w - CARD_PAD * 2f;
            float colW = two ? (inner - COL_GAP) / 2f : inner;
            int perLine = two ? 2 : 1;
            for (Row r : sec.rows) {
                r.measure(g, colW);
            }
            float h = CARD_PAD * 2f - ROW_GAP;
            for (int i = 0; i < sec.rows.size(); i += perLine) {
                float lh = sec.rows.get(i).height();
                if (two && i + 1 < sec.rows.size()) {
                    lh = Math.max(lh, sec.rows.get(i + 1).height());
                }
                h += lh + ROW_GAP;
            }
            if (cy + h >= viewTop && cy <= viewBottom) {
                g.panel(x, cy, w, h, CARD_R, Colors.withAlpha(Colors.SURFACE_2, 0.85f), Colors.LINE);
                if (two) {
                    g.vline(x + CARD_PAD + colW + COL_GAP / 2f, cy + CARD_PAD, h - CARD_PAD * 2f, Colors.withAlpha(Colors.BONE, 0.04f));
                }
                float ry = cy + CARD_PAD;
                for (int i = 0; i < sec.rows.size(); i += perLine) {
                    float lh = sec.rows.get(i).height();
                    if (two && i + 1 < sec.rows.size()) {
                        lh = Math.max(lh, sec.rows.get(i + 1).height());
                    }
                    if (ry + lh >= viewTop && ry <= viewBottom) {
                        Row a = sec.rows.get(i);
                        a.render(s, g, ui, x + CARD_PAD, ry, colW);
                        if (two && i + 1 < sec.rows.size()) {
                            Row b = sec.rows.get(i + 1);
                            b.render(s, g, ui, x + CARD_PAD + colW + COL_GAP, ry, colW);
                        }
                    }
                    ry += lh + ROW_GAP;
                }
            }
            cy += h + SECTION_GAP;
        }
        return cy - y;
    }

    // ---- rows -----------------------------------------------------------------------------------

    private static void rowHover(Gfx g, float x, float y, float w, float h, float hv) {
        if (hv > 0.01f) {
            g.round(x - 6f, y, w + 12f, h, W.CHIP_R, Colors.withAlpha(Colors.BONE, 0.035f * hv));
        }
    }

    static final class Toggle extends Row {
        private final BooleanSupplier get;
        private final Consumer<Boolean> set;

        Toggle(String key, String label, BooleanSupplier get, Consumer<Boolean> set) {
            super(key, label);
            this.get = get;
            this.set = set;
        }

        @Override
        void render(SettingsScreen s, Gfx g, Ui ui, float x, float y, float w) {
            String id = "row#" + key;
            float h = height();
            boolean on = get.getAsBoolean();
            rowHover(g, x, y, w, h, ui.hover(id));
            label(g, x, y, w, h, W.SWITCH_W + 30f);
            String state = Txt.tr(on ? "phase-core.state.on" : "phase-core.state.off");
            float sx = x + w - W.SWITCH_W;
            float sy = y + (ROW_H - W.SWITCH_H) / 2f;
            Txt.drawRight(g, state, sx - 6f, y + (ROW_H - Txt.height(g, Txt.SMALL)) / 2f, Txt.SMALL,
                    on ? Colors.DUST : Colors.ASH);
            W.drawSwitch(ui, g, id, sx, sy, on);
            ui.click(id, x - 6f, y, w + 12f, h, () -> set.accept(!get.getAsBoolean()));
        }
    }

    static final class Slider extends Row {
        private final double min;
        private final double max;
        private final double step;
        private final DoubleSupplier get;
        private final DoubleConsumer set;
        private final DoubleFunction<String> format;
        private final boolean live;

        Slider(String key, String label, double min, double max, double step, DoubleSupplier get, DoubleConsumer set,
               DoubleFunction<String> format, boolean live) {
            super(key, label);
            this.min = min;
            this.max = Math.max(min + 1e-9, max);
            this.step = step;
            this.get = get;
            this.set = set;
            this.format = format;
            this.live = live;
        }

        @Override
        float height() {
            return SLIDER_H + hintHeight();
        }

        double snap(double fraction) {
            double f = Math.max(0, Math.min(1, fraction));
            double v = min + f * (max - min);
            if (step > 0) {
                v = min + Math.round((v - min) / step) * step;
            }
            return Math.max(min, Math.min(max, v));
        }

        @Override
        void render(SettingsScreen s, Gfx g, Ui ui, float x, float y, float w) {
            String id = "row#" + key;
            Double pending = s.pending(key);
            double value = pending != null ? pending : get.getAsDouble();
            float frac = (float) ((value - min) / (max - min));
            frac = Math.max(0f, Math.min(1f, frac));
            float hv = ui.hover(id);
            String v = format.apply(value);
            // numbers in the mono face, words (Off, Auto) in the text face
            boolean number = numeric(v);
            float vw = number ? Txt.monoWidth(g, v, Txt.BODY) : Txt.width(g, v, Txt.BODY, Weight.MEDIUM);
            // label and value on the same line as the labels of toggles and choices next to it
            float ly = y + (ROW_H - Txt.height(g, Txt.BODY)) / 2f;
            Txt.draw(g, Txt.fit(g, label, Txt.BODY, w - vw - 14f), x, ly, Txt.BODY, Colors.BONE);
            int vc = Colors.lerp(Colors.DUST, Colors.BONE, hv);
            if (number) {
                Txt.mono(g, v, x + w - vw, ly, Txt.BODY, vc);
            } else {
                Txt.draw(g, v, x + w - vw, ly, Txt.BODY, vc, Weight.MEDIUM);
            }
            hintLines(g, x, y + ROW_H - 2f);
            float ty = y + ROW_H + hintHeight() + 5f;
            float kr = Controls.KNOB_R;
            float tx = x + kr;
            float tw = w - kr * 2f;
            Controls.slider(g, tx, ty, tw, frac, hv);
            ui.drag(id, x - 4f, ty - 8f, w + 8f, 16f, new Ui.Drag() {
                @Override
                public void drag(float mx, float my) {
                    double nv = snap((mx - tx) / tw);
                    if (live) {
                        if (Math.abs(nv - get.getAsDouble()) > 1e-9) {
                            set.accept(nv);
                        }
                    } else {
                        s.setPending(key, nv);
                    }
                }

                @Override
                public void release(float mx, float my) {
                    Double p = s.takePending(key);
                    if (p != null && Math.abs(p - get.getAsDouble()) > 1e-9) {
                        set.accept(p);
                    }
                }
            });
        }
    }

    /** True when a value starts with a number (a sign, a digit): such values are set in the mono face. */
    static boolean numeric(String v) {
        if (v == null || v.isEmpty()) {
            return false;
        }
        char c = v.charAt(0);
        return Character.isDigit(c) || ((c == '-' || c == '+' || c == '−') && v.length() > 1 && Character.isDigit(v.charAt(1)));
    }

    static final class Choice extends Row {
        private final String[] options;
        private final IntSupplier get;
        private final IntConsumer set;

        Choice(String key, String label, String[] options, IntSupplier get, IntConsumer set) {
            super(key, label);
            this.options = options;
            this.get = get;
            this.set = set;
        }

        @Override
        void render(SettingsScreen s, Gfx g, Ui ui, float x, float y, float w) {
            float h = height();
            float need = 0;
            for (String o : options) {
                need += Txt.width(g, o, Txt.BODY, Weight.MEDIUM) + 18f;
            }
            float segW = Math.min(w * 0.62f, Math.max(96f, need + 4f));
            label(g, x, y, w, h, segW);
            W.segmented(ui, g, "row#" + key, x + w - segW, y + (ROW_H - 18f) / 2f, segW, 18f, options, get.getAsInt(), i -> {
                if (i != get.getAsInt()) {
                    set.accept(i);
                }
            });
        }
    }

    /** A key binding: the key chip starts capture, the arrow puts back the default, right click unbinds. */
    static final class Bind extends Row {
        final KeyBinding binding;

        Bind(String key, String label, KeyBinding binding) {
            super(key, label);
            this.binding = binding;
        }

        @Override
        void render(SettingsScreen s, Gfx g, Ui ui, float x, float y, float w) {
            float h = height();
            String id = "bind#" + binding.getTranslationKey();
            boolean capturing = s.capturing(binding);
            boolean unbound = binding.isUnbound();
            boolean conflict = !unbound && s.conflict(binding);
            String text = capturing ? Txt.tr("phase-core.clickgui.press_key")
                    : unbound ? Txt.tr("phase-core.clickgui.no_key") : KeyLabels.of(binding);
            float chipW = Math.max(78f, Math.min(118f, Txt.width(g, text, Txt.BODY, Weight.MEDIUM) + 22f));
            float resetW = binding.isDefault() ? 0f : 20f;
            float rowHv = ui.hover("row#" + key);
            rowHover(g, x, y, w, h, Math.max(rowHv, s.filtered(binding) ? 0.6f : 0f));
            label(g, x, y, w, h, chipW + resetW + 8f);
            float cx = x + w - chipW;
            float cy = y + (ROW_H - 18f) / 2f;
            float hv = ui.hover(id);
            int edge = capturing ? ThemeAccent.current() : conflict ? Colors.CORAL : Colors.lerp(Colors.LINE, Colors.LINE_STRONG, hv);
            int fill = capturing ? Colors.withAlpha(ThemeAccent.current(), 0.16f)
                    : conflict ? Colors.withAlpha(Colors.CORAL, 0.10f + 0.06f * hv) : Colors.withAlpha(Colors.BONE, 0.04f + 0.04f * hv);
            g.round(cx, cy, chipW, 18f, 3f, fill);
            g.stroke(cx, cy, chipW, 18f, 3f, g.px(), edge);
            if (capturing) {
                g.stroke(cx - 2f, cy - 2f, chipW + 4f, 22f, 5f, g.px(), Colors.withAlpha(ThemeAccent.current(), 0.4f));
            }
            int tc = capturing ? Colors.BONE : unbound ? Colors.ASH : conflict ? Colors.CORAL : Colors.BONE;
            // a real key is a key cap in the mono face; "press a key" and "none" stay words
            boolean key = !capturing && !unbound;
            float ks = 0.9f;
            if (key) {
                String fitted = Txt.fit(g, Family.MONO, text, ks, chipW - 10f, Weight.MEDIUM);
                float tw = Txt.width(g, Family.MONO, fitted, ks, Weight.MEDIUM);
                Txt.mono(g, fitted, cx + (chipW - tw) / 2f, cy + (18f - Txt.height(g, ks, Family.MONO)) / 2f, ks, tc);
            } else {
                String fitted = Txt.fit(g, text, Txt.BODY, chipW - 10f, Weight.MEDIUM);
                float tw = Txt.width(g, fitted, Txt.BODY, Weight.MEDIUM);
                Txt.draw(g, fitted, cx + (chipW - tw) / 2f, cy + (18f - Txt.height(g, Txt.BODY)) / 2f, Txt.BODY, tc, Weight.MEDIUM);
            }
            ui.click(id, cx, cy, chipW, 18f, () -> s.startCapture(binding), () -> s.unbind(binding));
            if (resetW > 0) {
                W.icon(ui, g, id + "#reset", cx - 19f, cy + 1f, 16f, Icon.REFRESH, false, () -> s.resetBinding(binding));
            }
            if (conflict) {
                // a conflicting row opens the list of everything on that key
                ui.click("row#" + key, x - 6f, y, w - chipW - resetW, h, () -> s.filterKey(binding));
            }
        }
    }

    static final class Button extends Row {
        private final String action;
        private final Icon icon;
        private final Runnable run;

        Button(String key, String label, String action, Icon icon, Runnable run) {
            super(key, label);
            this.action = action;
            this.icon = icon;
            this.run = run;
        }

        @Override
        void render(SettingsScreen s, Gfx g, Ui ui, float x, float y, float w) {
            float h = height();
            float bw = W.labelWidth(g, action, icon, Txt.BODY) + 22f;
            label(g, x, y, w, h, bw);
            W.secondary(ui, g, "row#" + key, x + w - bw, y + (ROW_H - 18f) / 2f, bw, 18f, action, icon, true, run);
        }
    }

    /** Empty state of a list or search. */
    static void empty(Gfx g, float x, float y, float w, String title, String hint) {
        Icons.draw(g, Icon.SEARCH, x + w / 2f, y + 22f, 18f, Colors.ASH);
        Txt.drawCenter(g, title, x + w / 2f, y + 42f, Txt.BODY, Colors.BONE);
        if (hint != null) {
            Txt.drawCenter(g, hint, x + w / 2f, y + 56f, Txt.SMALL, Colors.DUST);
        }
    }
}
