package dev.phasecore.ui.settings;

import dev.phasecore.PhaseCoreClient;
import dev.phasecore.PhaseKeys;
import dev.phasecore.ui.Ui;
import dev.phasecore.ui.W;
import dev.phasecore.ui.core.Anim;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.core.ThemeAccent;
import dev.phasecore.ui.core.Motion;
import dev.phasecore.ui.render.FontTiers.Family;
import dev.phasecore.ui.render.FontTiers.Weight;
import dev.phasecore.ui.render.Gfx;
import dev.phasecore.ui.render.Icons;
import dev.phasecore.ui.render.Icons.Icon;
import dev.phasecore.ui.render.Txt;
import dev.phasecore.ui.screen.ModulesScreen;
import dev.phasecore.ui.screen.PhaseScreen;
import dev.phasecore.ui.screen.ScreenReplacer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.option.OptionsScreen;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The one settings screen of Phase Core, in place of the vanilla options: a glass panel with navigation
 * and live search on the left (game sections, then Phase Core), the section on the right. Game options
 * are the real {@code GameOptions}; heavy ones (distances, GUI scale, mipmaps) apply when the slider is
 * released or the screen is left, like vanilla.
 */
public final class SettingsScreen extends PhaseScreen {
    private static final float NAV_W_MIN = 128f;
    private static final float NAV_W_MAX = 172f;
    private static final float SCROLLBAR_GUTTER = 10f;
    private static final float SCROLLBAR_W = 3.5f;
    private static final int QUERY_MAX = 40;
    /** Size of the small caps captions (group names, Minecraft / Phase Core above the title). */
    private static final float CAPS = 0.76f;

    enum Focus { NONE, NAV, PAGE }

    private Page page;
    private int videoTab;
    private String query = "";
    private String pageQuery = "";
    private Focus focus = Focus.NONE;
    private float scroll;
    private float maxScroll;
    private final Anim scrollAnim = Anim.move(0f, 220f);
    private final Anim bodyFade = Anim.fade(1f, 120f);
    private KeyBinding capture;
    /** The char event that follows a key bound by capture must not start a search; cleared each frame. */
    private boolean swallowChar;
    private String keyFilter;
    private BindConflicts conflicts = BindConflicts.of(List.<KeyBinding>of(), b -> null);
    private final Map<String, Double> pending = new HashMap<>();
    private Runnable overlay;
    private final float[] navField = new float[4];
    private final float[] pageField = new float[4];
    private int mipmapAtOpen;
    final SkinPreview skin = new SkinPreview();
    final PackList packs = new PackList(this);
    final ShaderList shaders = new ShaderList(this);
    final LanguageList languages = new LanguageList(this);

    public SettingsScreen(Screen parent) {
        this(parent, Page.VIDEO);
    }

    public SettingsScreen(Screen parent, Page start) {
        super(Text.translatable("phase-core.settings.title"), parent);
        this.page = start;
        // not in init(): a window resize calls it again and would drop a pending mipmap change
        this.mipmapAtOpen = net.minecraft.client.MinecraftClient.getInstance().options.getMipmapLevels().getValue();
    }

    @Override
    public void removed() {
        super.removed();
        pending.clear();
        capture = null;
        packs.close();
        shaders.close();
        client.options.write();
        int mip = client.options.getMipmapLevels().getValue();
        if (mip != mipmapAtOpen) {
            client.setMipmapLevels(mip);
            client.reloadResourcesConcurrently();
            mipmapAtOpen = mip;
        }
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return false;
    }

    // ---- state used by pages and rows -----------------------------------------------------------

    Page page() {
        return page;
    }

    int videoTab() {
        return videoTab;
    }

    void open(Page value, int tab) {
        boolean changed = value != page || tab != videoTab || !query.isEmpty();
        page = value;
        videoTab = Math.max(0, tab);
        query = "";
        pageQuery = "";
        keyFilter = null;
        if (focus == Focus.NAV || focus == Focus.PAGE) {
            focus = Focus.NONE;
        }
        if (changed) {
            scroll = 0f;
            scrollAnim.snap(0f);
            bodyFade.snap(0f);
            bodyFade.set(1f);
        }
    }

    Double pending(String key) {
        return pending.get(key);
    }

    void setPending(String key, double value) {
        pending.put(key, value);
    }

    Double takePending(String key) {
        return pending.remove(key);
    }

    String pageQuery() {
        return pageQuery;
    }

    boolean capturing(KeyBinding binding) {
        return capture == binding;
    }

    boolean conflict(KeyBinding binding) {
        return conflicts.conflict(binding.getBoundKeyTranslationKey());
    }

    BindConflicts conflicts() {
        return conflicts;
    }

    String keyFilter() {
        return keyFilter;
    }

    void setKeyFilter(String key) {
        keyFilter = key == null || key.equals(keyFilter) ? null : key;
        scroll = Math.min(scroll, 0f);
    }

    boolean filtered(KeyBinding binding) {
        return keyFilter != null && keyFilter.equals(binding.getBoundKeyTranslationKey());
    }

    void filterKey(KeyBinding binding) {
        if (binding.isUnbound()) {
            return;
        }
        setKeyFilter(binding.getBoundKeyTranslationKey());
    }

    void startCapture(KeyBinding binding) {
        capture = capture == binding ? null : binding;
        focus = Focus.NONE;
    }

    void unbind(KeyBinding binding) {
        bind(binding, InputUtil.UNKNOWN_KEY);
    }

    void resetBinding(KeyBinding binding) {
        bind(binding, binding.getDefaultKey());
    }

    void resetAllBindings() {
        for (KeyBinding b : client.options.allKeys) {
            b.setBoundKey(b.getDefaultKey());
        }
        KeyBinding.updateKeysByCode();
        client.options.write();
        keyFilter = null;
        toast(Txt.tr("phase-core.settings.controls.reset_done"));
    }

    private void bind(KeyBinding binding, InputUtil.Key key) {
        client.options.setKeyCode(binding, key);
        KeyBinding.updateKeysByCode();
        capture = null;
    }

    /** Drawn after the page, above everything (key tooltips). */
    void overlay(Runnable value) {
        overlay = value;
    }

    void showToast(String message) {
        toast(message);
    }

    void openPopoverFor(Popover value) {
        openPopover(value);
    }

    void dismissPopover() {
        closePopover();
    }

    float uiToGui() {
        return scale.toGui;
    }

    /** The page search field (languages, packs); returns its width. */
    float pageSearch(Gfx g, float x, float y, float w) {
        pageField[0] = x;
        pageField[1] = y;
        pageField[2] = w;
        pageField[3] = 20f;
        field(g, "page#search", x, y, w, 20f, pageQuery, Txt.tr("phase-core.settings.search_list"), focus == Focus.PAGE,
                () -> pageQuery = "");
        return w;
    }

    // ---- drawing --------------------------------------------------------------------------------

    @Override
    protected void renderBackdrop(DrawContext context, Gfx g, float delta) {
        if (inWorld()) {
            super.renderBackdrop(context, g, delta);
            return;
        }
        renderSky(context, g, delta, 0.6f);
        g.rect(0, 0, uw, uh, Colors.withAlpha(Colors.NIGHT, 0.45f));
    }

    @Override
    protected void renderUi(Gfx g, float mx, float my, float delta) {
        overlay = null;
        swallowChar = false;
        pageField[2] = 0f;
        conflicts = BindConflicts.of(Arrays.asList(client.options.allKeys), KeyBinding::getBoundKeyTranslationKey);
        float padX = Math.max(10f, Math.min(24f, uw * 0.025f));
        float padY = Math.max(10f, Math.min(24f, Math.min(uw * 0.025f, uh * 0.032f)));
        float pw = g.snap(Math.min(uw - padX * 2f, 1180f));
        float ph = g.snap(uh - padY * 2f);
        float px = g.snap((uw - pw) / 2f);
        float py = g.snap(padY);
        // one window on surface-1 with the rim of light; a little glass over the world, solid over the menus
        g.shadow(px, py, pw, ph, W.MODAL_R, 0f, 20f, 10f, 30f, Colors.withAlpha(0xFF000000, 0.5f));
        g.panel(px, py, pw, ph, W.MODAL_R, Colors.withAlpha(Colors.SURFACE_1, inWorld() ? 0.93f : 0.97f), Colors.LINE);
        ui.block("settings#panel", px, py, pw, ph);

        float navW = g.snap(Math.max(NAV_W_MIN, Math.min(NAV_W_MAX, pw * 0.19f)));
        nav(g, px, py, navW, ph);

        float cx = g.snap(px + navW + 22f);
        float cw = g.snap(pw - navW - 36f);
        content(g, cx, py, cw, ph);
        if (overlay != null) {
            overlay.run();
        }
    }

    // ---- navigation -----------------------------------------------------------------------------

    private void nav(Gfx g, float x, float y, float w, float h) {
        g.round(x + 1f, y + 1f, w, h - 2f, W.MODAL_R - 1f, Colors.withAlpha(Colors.NIGHT, 0.35f));
        g.vline(x + w, y + 10f, h - 20f, Colors.LINE);

        float iy = y + 14f;
        W.icon(ui, g, "settings#back", x + 10f, iy, 18f, Icon.BACK, false, this::close);
        float ts = 1.29f;
        Txt.draw(g, Family.DISPLAY, Txt.fit(g, Family.DISPLAY, Txt.tr("phase-core.settings.title"), ts, w - 44f, Weight.SEMIBOLD),
                x + 34f, iy + (18f - Txt.height(g, ts, Family.DISPLAY)) / 2f, ts, Colors.BONE, Weight.SEMIBOLD, false);
        boolean tight = h < 400f;
        iy += tight ? 26f : 30f;
        navField[0] = x + 10f;
        navField[1] = iy;
        navField[2] = w - 20f;
        navField[3] = 20f;
        field(g, "nav#search", x + 10f, iy, w - 20f, 20f, query, Txt.tr("phase-core.settings.search"), focus == Focus.NAV,
                () -> query = "");
        iy += tight ? 24f : 30f;

        float footer = 26f;
        Page[] pages = Page.values();
        float caption = tight ? 13f : 16f;
        float groupGap = tight ? 4f : 8f;
        float captions = 2 * caption + groupGap;
        float itemH = Math.max(12f, Math.min(20f, (y + h - 12f - footer - iy - captions) / pages.length - 1f));
        boolean searching = !query.isEmpty();

        float activeY = -1f;
        float[] ys = new float[pages.length];
        float cy = iy;
        for (int i = 0; i < pages.length; i++) {
            if (i == 0 || pages[i].game != pages[i - 1].game) {
                if (i > 0) {
                    cy += groupGap;
                }
                String cap = Txt.tr(pages[i].game ? "phase-core.settings.group.game" : "phase-core.settings.group.phase");
                Txt.caps(g, cap, x + 14f, cy + caption - 11f, CAPS, Colors.ASH);
                cy += caption;
            }
            ys[i] = cy;
            if (pages[i] == page) {
                activeY = cy;
            }
            cy += itemH + 1f;
        }
        Anim slide = ui.anim("nav#slide", () -> Anim.move(ys[page.ordinal()], 420f));
        slide.set(activeY);
        Anim show = ui.anim("nav#show", () -> Anim.fade(1f));
        show.set(!searching);
        if (show.get() > 0.01f) {
            g.pushAlpha(show.get());
            // as in the Pult: a faint bone fill and a thin bar of the accent on the left
            g.round(x + 6f, slide.get(), w - 12f, itemH, 6f, Colors.withAlpha(Colors.BONE, 0.07f));
            g.rect(g.snap(x + 6f), g.snap(slide.get() + itemH * 0.25f), Math.max(g.px(), 1f), g.snap(itemH * 0.5f),
                    ThemeAccent.current());
            g.popAlpha();
        }
        for (int i = 0; i < pages.length; i++) {
            Page p = pages[i];
            String id = "nav#" + p.id;
            float hv = ui.hover(id);
            boolean active = p == page && !searching;
            if (!active && hv > 0.01f) {
                g.round(x + 6f, ys[i], w - 12f, itemH, 6f, Colors.withAlpha(Colors.BONE, 0.04f * hv));
            }
            int color = active ? Colors.BONE : Colors.lerp(Colors.DUST, Colors.BONE, hv);
            Icons.draw(g, p.icon, x + 19f, ys[i] + itemH / 2f, 11f, color);
            Txt.draw(g, Txt.fit(g, Txt.tr(p.titleKey()), Txt.BODY, w - 46f, Weight.MEDIUM), x + 30f,
                    ys[i] + (itemH - Txt.height(g, Txt.BODY)) / 2f, Txt.BODY, color, Weight.MEDIUM);
            if (p == Page.MODULES) {
                Icons.draw(g, Icon.CHEVRON_RIGHT, x + w - 16f, ys[i] + itemH / 2f, 8f, Colors.ASH);
            }
            ui.click(id, x + 6f, ys[i], w - 12f, itemH, () -> open(p, 0));
        }

        // vanilla destinations Phase does not cover (accessibility, online, difficulty, credits)
        String more = Txt.tr("phase-core.settings.more_vanilla");
        float fy = y + h - 10f - 20f;
        String id = "nav#vanilla";
        float hv = ui.hover(id);
        g.round(x + 6f, fy, w - 12f, 20f, 6f, Colors.withAlpha(Colors.BONE, 0.05f * hv));
        Txt.draw(g, Txt.fit(g, more, Txt.SMALL, w - 40f), x + 14f, fy + (20f - Txt.height(g, Txt.SMALL)) / 2f, Txt.SMALL,
                Colors.lerp(Colors.DUST, Colors.BONE, hv));
        Icons.draw(g, Icon.CHEVRON_RIGHT, x + w - 16f, fy + 10f, 8f, Colors.lerp(Colors.DUST, Colors.BONE, hv));
        ui.click(id, x + 6f, fy, w - 12f, 20f, () -> {
            ScreenReplacer.allowVanillaOnce();
            client.setScreen(new OptionsScreen(this, client.options));
        });
    }

    /** Text field look; typing goes to the focused one. */
    private void field(Gfx g, String id, float x, float y, float w, float h, String text, String placeholder, boolean focused,
                       Runnable clear) {
        float hv = ui.hover(id);
        // fields: surface-2 with a hairline, the accent when focused
        g.round(x, y, w, h, W.BUTTON_R, Colors.lerp(Colors.SURFACE_2, Colors.SURFACE_3, hv * 0.5f));
        g.stroke(x, y, w, h, W.BUTTON_R, g.px(), focused ? ThemeAccent.current() : Colors.lerp(Colors.LINE, Colors.LINE_STRONG, hv));
        if (focused) {
            g.stroke(x - 2f, y - 2f, w + 4f, h + 4f, W.BUTTON_R + 2f, g.px(), Colors.withAlpha(ThemeAccent.current(), 0.35f));
        }
        Icons.draw(g, Icon.SEARCH, x + 11f, y + h / 2f, 9.5f, Colors.ASH);
        float tx = x + 21f;
        float ty = y + (h - Txt.height(g, Txt.BODY)) / 2f;
        float room = w - 21f - (text.isEmpty() ? 8f : 22f);
        if (text.isEmpty()) {
            Txt.draw(g, Txt.fit(g, placeholder, Txt.BODY, room), tx, ty, Txt.BODY, Colors.DUST);
        } else {
            String shown = text;
            while (shown.length() > 1 && Txt.width(g, shown, Txt.BODY) > room) {
                shown = shown.substring(1);
            }
            Txt.draw(g, shown, tx, ty, Txt.BODY, Colors.BONE);
        }
        ui.click(id, x, y, w, h, () -> {
        });
        if (focused && (Motion.reduced() || Motion.millis() % 1000 < 560)) {
            String shown = text;
            while (shown.length() > 1 && Txt.width(g, shown, Txt.BODY) > room) {
                shown = shown.substring(1);
            }
            float caret = tx + (text.isEmpty() ? 0f : Txt.width(g, shown, Txt.BODY)) + 1f;
            g.rect(caret, ty - 1f, g.px() * 1.5f, Txt.height(g, Txt.BODY) + 2f, Colors.BONE);
        }
        if (!text.isEmpty()) {
            W.icon(ui, g, id + "#clear", x + w - 18f, y + (h - 14f) / 2f, 14f, Icon.CLOSE, false, clear);
        }
    }

    // ---- content --------------------------------------------------------------------------------

    private void content(Gfx g, float x, float y, float w, float h) {
        boolean searching = !query.isEmpty();
        Form form;
        String caption;
        String title;
        String subtitle;
        if (searching) {
            form = searchForm();
            caption = Txt.tr("phase-core.settings.title");
            title = Txt.tr("phase-core.settings.search_title");
            int n = 0;
            for (Form.Section s : form.sections) {
                n += s.rows.size();
            }
            subtitle = Txt.tr("phase-core.settings.search_count", n, query);
        } else {
            form = new Form(page, videoTab, Txt.tr(page.titleKey()));
            Pages.build(this, form, page, videoTab, false);
            caption = page.game ? "Minecraft" : "Phase Core";
            title = Txt.tr(page.titleKey());
            subtitle = Txt.tr(page.subtitleKey());
        }

        float hy = g.snap(y + 18f);
        float bodyTop = g.snap(hy + 46f);
        String[] tabs = searching ? new String[0] : page.tabKeys();
        if (tabs.length > 0) {
            bodyTop = g.snap(bodyTop + 26f);
        }
        float bodyBottom = g.snap(y + h - 12f);
        float viewH = bodyBottom - bodyTop;
        // reserve a constant right gutter for the scrollbar so card widths never jump across tabs
        float bodyW = g.snap(Math.max(120f, w - SCROLLBAR_GUTTER));

        // body first: header widgets registered afterwards win over rows scrolled under them
        scroll = Math.max(0f, Math.min(maxScroll, scroll));
        scrollAnim.set(scroll);
        float sy = g.snap(scrollAnim.get());
        ui.scroll("settings#body", x - 8f, bodyTop, w + 12f, viewH, amount -> {
            if (maxScroll <= 0f) {
                return false;
            }
            scroll = Math.max(0f, Math.min(maxScroll, scroll - amount * 32f));
            return true;
        });
        float fade = bodyFade.get();
        g.scissor(x - 8f, bodyTop, bodyW + 14f, viewH, scale.toGui, 0, 0);
        g.pushAlpha(fade);
        float top = bodyTop + 2f - sy;
        float contentH;
        if (searching && form.sections.isEmpty()) {
            Form.empty(g, x, bodyTop + 20f, bodyW, Txt.tr("phase-core.clickgui.nothing"), Txt.tr("phase-core.settings.search_empty"));
            contentH = 80f;
        } else {
            contentH = form.render(this, g, ui, x, top, bodyW, bodyTop - 40f, bodyBottom + 40f) + 2f;
        }
        g.popAlpha();
        g.endScissor();
        maxScroll = Math.max(0f, contentH - viewH);
        if (maxScroll > 0f) {
            float barX = g.snap(x + bodyW + (SCROLLBAR_GUTTER - SCROLLBAR_W) / 2f);
            g.round(barX, bodyTop + 2f, SCROLLBAR_W, viewH - 4f, SCROLLBAR_W / 2f, Colors.withAlpha(Colors.BONE, 0.04f));
            float bar = Math.max(22f, (viewH - 4f) * viewH / contentH);
            float by = bodyTop + 2f + (viewH - 4f - bar) * (sy / maxScroll);
            g.round(barX, by, SCROLLBAR_W, bar, SCROLLBAR_W / 2f, Colors.withAlpha(Colors.BONE, 0.38f));
        }
        ui.block("settings#head", x - 8f, y, w + 12f, bodyTop - y);
        // rows just outside the view are drawn clipped but still register hits: cover them
        ui.block("settings#foot", x - 8f, bodyBottom, w + 12f, y + h - bodyBottom + 48f);

        // fixed header and sub-tab bar (never jump or fade when switching tabs)
        Txt.caps(g, caption, x, hy, CAPS, Colors.ASH);
        float actionsLeft = searching ? x + bodyW : Pages.actions(this, g, ui, page, x + bodyW, hy + 2f);
        float titleRoom = actionsLeft - x - 12f;
        Txt.draw(g, Family.DISPLAY, Txt.fit(g, Family.DISPLAY, title, Txt.TITLE, titleRoom, Weight.SEMIBOLD), x, hy + 13f, Txt.TITLE,
                Colors.BONE, Weight.SEMIBOLD, false);
        Txt.draw(g, Txt.fit(g, subtitle, Txt.SMALL, titleRoom), x, hy + 30f, Txt.SMALL, Colors.DUST);
        if (tabs.length > 0) {
            String[] labels = new String[tabs.length];
            for (int i = 0; i < tabs.length; i++) {
                labels[i] = Txt.tr(tabs[i]);
            }
            float ty = hy + 46f;
            W.tabs(ui, g, "settings#tabs", x - 10f, ty, 18f, labels, videoTab, i -> open(page, i));
            g.hline(x, ty + 22f, bodyW, Colors.LINE);
        }
    }

    /** Every searchable row of every page, best matches first, grouped by where they live. */
    private Form searchForm() {
        record Entry(Page page, int tab, String crumb, Form.Section section, Form.Row row) {
        }
        List<Entry> entries = new ArrayList<>();
        for (Page p : Page.values()) {
            String[] tabs = p.tabKeys();
            int count = Math.max(1, tabs.length);
            for (int t = 0; t < count; t++) {
                String crumb = Txt.tr(p.titleKey()) + (tabs.length > 0 ? " › " + Txt.tr(tabs[t]) : "");
                Form f = new Form(p, t, crumb);
                Pages.build(this, f, p, t, true);
                final int tab = t;
                f.rows((s, r) -> entries.add(new Entry(p, tab, crumb, s, r)));
            }
        }
        List<Entry> hits = SettingsSearch.filter(query, entries, e -> e.row.label,
                e -> e.crumb + " " + (e.section.title == null ? "" : e.section.title) + " "
                        + (e.row.hint == null ? "" : e.row.hint) + " " + e.row.context);
        Form out = new Form(page, videoTab, "");
        Map<String, Form.Section> groups = new LinkedHashMap<>();
        for (Entry e : hits) {
            String title = e.crumb + (e.section.title == null ? "" : " › " + e.section.title);
            Form.Section s = groups.computeIfAbsent(title, k -> {
                Form.Section ns = new Form.Section(k);
                ns.openLabel = Txt.tr("phase-core.settings.open");
                ns.open = () -> open(e.page, e.tab);
                out.sections.add(ns);
                return ns;
            });
            s.rows.add(e.row);
        }
        return out;
    }

    // ---- input ----------------------------------------------------------------------------------

    private static boolean inside(float[] r, float x, float y) {
        return r[2] > 0 && x >= r[0] && x < r[0] + r[2] && y >= r[1] && y < r[1] + r[3];
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        float x = scale.toUnitsX(mouseX);
        float y = scale.toUnitsY(mouseY);
        if (capture != null) {
            // any mouse button can be bound, like in the vanilla controls
            bind(capture, InputUtil.Type.MOUSE.createFromCode(button));
            return true;
        }
        focus = inside(navField, x, y) ? Focus.NAV : inside(pageField, x, y) && pageVisibleField() ? Focus.PAGE : Focus.NONE;
        return super.mouseClicked(mouseX, mouseY, button);
    }

    private boolean pageVisibleField() {
        return query.isEmpty() && (page == Page.LANGUAGE || page == Page.PACKS || (page == Page.SHADERS && shaders.available()));
    }

    @Override
    protected boolean onKey(int keyCode, int scanCode, int modifiers) {
        if (capture != null) {
            KeyBinding b = capture;
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
                capture = null;
            } else if (keyCode == GLFW.GLFW_KEY_BACKSPACE || keyCode == GLFW.GLFW_KEY_DELETE) {
                bind(b, InputUtil.UNKNOWN_KEY);
            } else {
                bind(b, InputUtil.fromKeyCode(keyCode, scanCode));
            }
            swallowChar = true;
            return true;
        }
        boolean ctrl = (modifiers & GLFW.GLFW_MOD_CONTROL) != 0;
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            if (focus == Focus.NAV && !query.isEmpty()) {
                query = "";
            } else if (focus == Focus.PAGE && !pageQuery.isEmpty()) {
                pageQuery = "";
            } else if (focus != Focus.NONE) {
                focus = Focus.NONE;
            } else if (!query.isEmpty()) {
                query = "";
            } else if (keyFilter != null) {
                keyFilter = null;
            } else {
                close();
            }
            return true;
        }
        if (ctrl && keyCode == GLFW.GLFW_KEY_F) {
            focus = Focus.NAV;
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_BACKSPACE && focus != Focus.NONE) {
            if (focus == Focus.NAV) {
                query = ctrl || query.isEmpty() ? "" : query.substring(0, query.length() - 1);
                scroll = 0f;
            } else {
                pageQuery = ctrl || pageQuery.isEmpty() ? "" : pageQuery.substring(0, pageQuery.length() - 1);
            }
            return true;
        }
        if (focus == Focus.NONE && PhaseKeys.modules.matchesKey(keyCode, scanCode)) {
            client.setScreen(new ModulesScreen(this));
            return true;
        }
        if (focus == Focus.NONE && query.isEmpty() && keyCode == GLFW.GLFW_KEY_PAGE_DOWN) {
            scroll = Math.min(maxScroll, scroll + 160f);
            return true;
        }
        if (focus == Focus.NONE && query.isEmpty() && keyCode == GLFW.GLFW_KEY_PAGE_UP) {
            scroll = Math.max(0f, scroll - 160f);
            return true;
        }
        return false;
    }

    @Override
    protected boolean onChar(char chr) {
        if (capture != null || swallowChar) {
            swallowChar = false;
            return true;
        }
        if (Character.isISOControl(chr)) {
            return false;
        }
        if (focus == Focus.PAGE) {
            if (pageQuery.length() < QUERY_MAX) {
                pageQuery += chr;
            }
            return true;
        }
        if (focus == Focus.NONE) {
            if (!Character.isLetterOrDigit(chr)) {
                return false;
            }
            focus = Focus.NAV;
        }
        if (query.length() < QUERY_MAX) {
            query += chr;
            scroll = 0f;
        }
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (capture != null) {
            return onKey(keyCode, scanCode, modifiers);
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    protected boolean onScroll(float x, float y, float amount) {
        if (maxScroll > 0f) {
            scroll = Math.max(0f, Math.min(maxScroll, scroll - amount * 32f));
            return true;
        }
        return false;
    }

    /** Opens the Phase settings on a page (lobby menu entry, even when vanilla options are chosen). */
    public static SettingsScreen at(Screen parent, Page page) {
        return new SettingsScreen(parent, page);
    }

    Ui ui() {
        return ui;
    }

    net.minecraft.client.MinecraftClient mc() {
        return client;
    }

    void openModules() {
        client.setScreen(new ModulesScreen(this));
    }

    void openHudEditor() {
        client.setScreen(new dev.phasecore.ui.screen.HudEditorScreen(this));
    }

    void openWardrobe() {
        client.setScreen(new dev.phasecore.ui.screen.WardrobeScreen(this));
    }

    static PhaseCoreClient core() {
        return PhaseCoreClient.get();
    }
}
