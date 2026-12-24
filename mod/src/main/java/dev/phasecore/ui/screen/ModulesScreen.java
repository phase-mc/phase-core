package dev.phasecore.ui.screen;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.phasecore.Features;
import dev.phasecore.PhaseCoreClient;
import dev.phasecore.PhaseKeys;
import dev.phasecore.hud.HudLook;
import dev.phasecore.module.Module;
import dev.phasecore.module.ModuleCategory;
import dev.phasecore.module.ModuleManager;
import dev.phasecore.module.UndoStack;
import dev.phasecore.sync.LanguageSync;
import dev.phasecore.sync.LauncherSync;
import dev.phasecore.ui.Ui;
import dev.phasecore.ui.W;
import dev.phasecore.ui.core.Anim;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.core.Motion;
import dev.phasecore.ui.core.ThemeAccent;
import dev.phasecore.ui.render.Brand;
import dev.phasecore.ui.render.FontTiers.Family;
import dev.phasecore.ui.render.FontTiers.Weight;
import dev.phasecore.ui.render.Gfx;
import dev.phasecore.ui.render.Icons;
import dev.phasecore.ui.render.Icons.Icon;
import dev.phasecore.ui.render.Txt;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.util.InputUtil;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL11;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * The Pult (Right Shift, in game and in the menu): one glass window over the world or the lobby. The header holds
 * the mark, the search (typing anywhere searches), the loaded config, the accent and undo; categories run down
 * the left, the tiles of the open category fill the middle, the inspector on the right shows the selected module
 * live with its settings. Holding Alt fades the window so the world shows; Ctrl+Z undoes the last of up to 50
 * changes.
 */
public final class ModulesScreen extends PhaseScreen implements ModuleList.Host, VisualsScreen.Host, ConfigsPopover.Host {
    private enum Focus { TILES, INSPECTOR }

    /** One history for the whole session, so Ctrl+Z still works after the Pult was closed and opened. */
    private static final UndoStack UNDO = new UndoStack();
    /** How often the header compares the live state with the loaded config. */
    private static final double CONFIG_CHECK_MS = 500;
    /** Widest name of a config in the header chip. */
    private static final float CHIP_NAME_W = 132f;
    private static final float PEEK = 0.06f;
    /** Night over the world behind the window: lighter over the blur, deeper when the player turned the blur off. */
    private static final float WORLD_VEIL_BLURRED = 0.5f;
    private static final float WORLD_VEIL = 0.55f;

    private final SpaceSwitch rail = new SpaceSwitch();
    private final ModuleList list = new ModuleList();
    private final VisualsScreen inspector = new VisualsScreen();
    private final Map<ModuleCategory, List<ModuleList.Tile>> tilesOf = new EnumMap<>(ModuleCategory.class);
    private final List<Module> all;
    private final int[] counts = new int[ModuleCategory.values().length];
    private final Anim open = Anim.fade(0f, 200f);
    private final Anim peek = Anim.fade(0f, 200f);
    private final ConfigsPopover configs = new ConfigsPopover(this);
    private ModuleCategory category;
    private String query = "";
    private Focus focus = Focus.TILES;
    private boolean keyboard;
    private boolean swallowSpace;
    private boolean opened;
    private float shiftY;
    private float chipX;
    private float chipY;
    private float chipW;
    private int epoch = -1;
    private String titleText = "";
    private String searchHint = "";
    private String categoryTitle = "";
    private String categoryNote = "";
    private String configLabel = "";
    private String configName = "";
    private String modifiedMark = "";
    private boolean configModified;
    private String peekHint = "";
    private final String[] footer = new String[6];
    private String scaleFooter = "";
    private String scaleShown = "";
    private double configCheckedAt = -1e9;
    private final String[] pageValues = new String[SystemPage.values().length];
    private final int[] pageCodes = new int[SystemPage.values().length];
    private int resultsCount = -1;
    private final Runnable[] accentActions = new Runnable[ThemeAccent.values().length];
    private final java.util.function.Consumer<ModuleCategory> pickCategory = c -> {
        keyboard = false;
        showCategory(c, null);
    };
    private final Runnable toggleConfigs = () -> {
        if (popoverOpen(configs)) {
            closePopover();
        } else {
            configs.opened();
            openPopover(configs);
        }
    };
    private final Runnable openScale = () -> {
        keyboard = false;
        showCategory(ModuleCategory.SYSTEM, null);
        selectPage(SystemPage.SCALE);
    };
    private final Runnable openHands = () -> client.setScreen(Features.viewModel.editor(this));
    private final Runnable openHud = () -> client.setScreen(new HudEditorScreen(this));

    public ModulesScreen(Screen parent) {
        super(Text.translatable("phase-core.clickgui.title"), parent);
        skipOpening();
        all = PhaseCoreClient.get().modules().all();
        for (ModuleCategory c : ModuleCategory.values()) {
            counts[c.ordinal()] = c.holdsModules() ? modules().byCategory(c).size() : -1;
        }
        category = ModuleCategory.byId(PhaseCoreClient.get().config().data().pultCategory);
        java.util.Arrays.fill(pageCodes, Integer.MIN_VALUE);
        for (ThemeAccent t : ThemeAccent.values()) {
            accentActions[t.ordinal()] = () -> pickAccent(t);
        }
        showCategory(category, null);
    }

    /** The Pult for the Right Shift key: opens with the category used last. */
    public static Screen open(Screen parent) {
        return new ModulesScreen(parent);
    }

    @Override
    protected void init() {
        super.init();
        if (!opened) {
            opened = true;
            open.snap(0f);
            open.set(1f);
        }
    }

    @Override
    public boolean shouldPause() {
        return false;
    }

    private static ModuleManager modules() {
        return PhaseCoreClient.get().modules();
    }

    // ---- content -------------------------------------------------------------------------------

    private List<ModuleList.Tile> tiles(ModuleCategory c) {
        return tilesOf.computeIfAbsent(c, k -> {
            List<ModuleList.Tile> out = new ArrayList<>();
            if (k.holdsModules()) {
                for (Module m : modules().byCategory(k)) {
                    out.add(ModuleList.Tile.of(m));
                }
            } else {
                for (SystemPage p : SystemPage.values()) {
                    out.add(ModuleList.Tile.of(p));
                }
            }
            return out;
        });
    }

    private void showCategory(ModuleCategory c, ModuleList.Tile keep) {
        category = c;
        query = "";
        var config = PhaseCoreClient.get().config();
        if (!config.data().pultCategory.equals(c.id())) {
            config.data().pultCategory = c.id();
            config.markDirty();
        }
        list.setTiles(tiles(c), keep);
        focus = Focus.TILES;
        showSelected(null);
    }

    private void search(String next) {
        query = next;
        if (query.isBlank()) {
            showCategory(category, list.selected());
            return;
        }
        ModuleList.Tile keep = list.selected();
        List<ModuleList.Tile> out = new ArrayList<>();
        ModuleCategory group = null;
        List<SearchField.Hit> hits = SearchField.search(query, all, Txt::tr);
        for (SearchField.Hit hit : hits) {
            if (hit.category() != group) {
                group = hit.category();
                out.add(ModuleList.Tile.heading(group));
            }
            out.add(hit.page() != null ? ModuleList.Tile.of(hit.page())
                    : hit.setting() != null ? ModuleList.Tile.found(hit.module(), hit.setting()) : ModuleList.Tile.of(hit.module()));
        }
        resultsCount = -1;
        list.setTiles(out, keep);
        focus = Focus.TILES;
        showSelected(null);
    }

    private void showSelected(ModuleList.Tile tile) {
        ModuleList.Tile t = tile != null ? tile : list.selected();
        if (t == null) {
            inspector.show(null, null, null);
        } else {
            inspector.show(t.module, t.page, t.setting);
        }
    }

    // ---- ModuleList.Host ------------------------------------------------------------------------

    @Override
    public void select(ModuleList.Tile tile) {
        list.select(tile);
        showSelected(tile);
        focus = Focus.TILES;
        keyboard = false;
    }

    @Override
    public void toggle(ModuleList.Tile tile) {
        select(tile);
        Module m = tile.module;
        if (m == null) {
            return;
        }
        if (m.blocked() != null) {
            toast(Txt.tr("phase-core.pult.limited_toast", Txt.tr(m.nameKey()), Txt.tr(m.blocked().translationKey())));
            return;
        }
        UNDO.toggle(Txt.tr(m.nameKey()), m);
        m.toggle();
    }

    @Override
    public String pageValue(SystemPage page) {
        int i = page.ordinal();
        int code = switch (page) {
            case ACCENT -> ThemeAccent.active().ordinal();
            case HUD_STYLE -> VisualsScreen.plateState() == 1 ? -1 : HudLook.active().ordinal();
            case SCALE -> Float.floatToIntBits(PhaseCoreClient.get().config().data().uiScale);
            case LANGUAGE -> LauncherSync.RU.equals(LanguageSync.currentSyncLanguage(client)) ? 0 : 1;
            case SERVER -> inWorld() ? SpaceSwitch.restricted(all) : -1;
        };
        if (code != pageCodes[i] || pageValues[i] == null) {
            pageCodes[i] = code;
            pageValues[i] = switch (page) {
                case ACCENT -> Txt.tr(ThemeAccent.active().nameKey());
                case HUD_STYLE -> Txt.tr(code < 0 ? "phase-core.pult.hud.plate_off" : HudLook.values()[code].nameKey());
                case SCALE -> inspector.scaleText();
                case LANGUAGE -> code == 0 ? "Русский" : "English";
                case SERVER -> code < 0 ? Txt.tr("phase-core.pult.server.value_menu") : Integer.toString(code);
            };
        }
        return pageValues[i];
    }

    // ---- VisualsScreen.Host ---------------------------------------------------------------------

    @Override
    public UndoStack undo() {
        return UNDO;
    }

    @Override
    public boolean inWorld() {
        return super.inWorld();
    }

    @Override
    public void go(Screen screen) {
        client.setScreen(screen);
    }

    @Override
    public Screen self() {
        return this;
    }

    // ---- layout ----------------------------------------------------------------------------------

    private float winW() {
        return Math.max(Math.min(uw - 24f, 600f), Math.min(1120f, Math.round(uw * 0.85f)));
    }

    private float winH() {
        return Math.max(Math.min(uh - 24f, 330f), Math.min(640f, Math.round(uh * 0.778f)));
    }

    private float headerH(float h) {
        return h >= 400f ? 38f : 34f;
    }

    private float footerH(float h) {
        return h >= 400f ? 26f : 24f;
    }

    // ---- drawing ---------------------------------------------------------------------------------

    @Override
    protected void renderBackdrop(DrawContext context, Gfx g, float delta) {
        peek.set(peeking());
        float p = peek.get();
        float o = open.get();
        // in a world: glass over the blurred world and HUD, with the player's own menu blur; without blur a deeper night
        // scrim keeps text over a bright sky readable. Over a menu a night scrim keeps its text from showing through.
        // Holding Alt drops both, so the world shows as it is.
        float veil = 0.7f;
        if (inWorld()) {
            boolean blurs = !Motion.instant() && client.options.getMenuBackgroundBlurrinessValue() >= 1f;
            veil = blurs ? WORLD_VEIL_BLURRED : WORLD_VEIL;
            // the HUD may still be waiting in the batch: it goes into the framebuffer first, so it blurs and dims with the
            // world, and its depth must not keep the window from covering it
            g.flush();
            context.draw();
            RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, MinecraftClient.IS_SYSTEM_MAC);
            if (blurs && p < 0.5f) {
                applyBlur(delta);
            }
        } else {
            if (parent instanceof LobbyScreen lobby) {
                // the Pult lies over the lobby, which keeps living underneath
                MatrixStack m = context.getMatrices();
                g.flush();
                m.push();
                m.scale(1f / scale.toGuiX, 1f / scale.toGuiY, 1f);
                lobby.render(context, -1, -1, delta);
                m.pop();
                // the lobby's text and icons wrote depth: without this they would show through the window
                context.draw();
                RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, MinecraftClient.IS_SYSTEM_MAC);
                Gfx.begin(context, scale.pixels);
            } else {
                renderSky(context, g, delta, 0f);
            }
        }
        g.rect(0, 0, uw, uh, Colors.withAlpha(Colors.NIGHT, veil * (1f - p) * o));
    }

    private boolean peeking() {
        if (inspector.capturing() || client == null) {
            return false;
        }
        long handle = client.getWindow().getHandle();
        return InputUtil.isKeyPressed(handle, GLFW.GLFW_KEY_LEFT_ALT) || InputUtil.isKeyPressed(handle, GLFW.GLFW_KEY_RIGHT_ALT);
    }

    private void strings() {
        if (epoch == Txt.epoch()) {
            return;
        }
        epoch = Txt.epoch();
        titleText = Txt.tr("phase-core.pult.title");
        searchHint = Txt.tr("phase-core.pult.search_hint");
        configLabel = Txt.tr("phase-core.pult.config");
        modifiedMark = Txt.tr("phase-core.configs.modified");
        peekHint = Txt.tr("phase-core.pult.peek_hint");
        footer[0] = Txt.tr("phase-core.pult.hint.peek");
        footer[1] = Txt.tr("phase-core.pult.hint.undo");
        footer[2] = Txt.tr("phase-core.pult.hint.reset");
        footer[3] = Txt.tr("phase-core.dock.hud");
        footer[4] = Txt.tr("phase-core.pult.hands");
        footer[5] = Txt.tr("phase-core.pult.key.rmb");
        scaleShown = "";
        resultsCount = -1;
        configCheckedAt = -1e9;
        java.util.Arrays.fill(pageCodes, Integer.MIN_VALUE);
        categoryTitle = "";
    }

    @Override
    protected void renderUi(Gfx g, float mx, float my, float delta) {
        strings();
        float o = open.get();
        float p = peek.get();
        float w = winW();
        float h = winH();
        float x = g.snap((uw - w) / 2f);
        float y = g.snap((uh - h) / 2f);
        shiftY = Motion.reduced() ? 0f : g.snap((1f - o) * 6f);
        MatrixStack m = g.ctx().getMatrices();
        g.flush();
        m.push();
        m.translate(0f, shiftY, 0f);
        g.pushAlpha(o * (1f - (1f - PEEK) * p));

        float r = 11f;
        g.shadow(x, y, w, h, r, 0f, 14f, 14f, 28f, Colors.withAlpha(0xFF000000, 0.45f));
        // without a world behind it the window is a dense surface rather than glass
        g.round(x, y, w, h, r, inWorld() ? Colors.GLASS : Colors.withAlpha(Colors.SURFACE_1, 0.97f));
        g.rim(x, y, w, h, r, ThemeAccent.current());
        ui.block("pult", x, y, w, h);

        float hh = headerH(h);
        float fh = footerH(h);
        float railW = Math.max(108f, Math.min(150f, w * 0.162f));
        float inspW = Math.max(182f, Math.min(290f, w * 0.297f));
        float bodyY = y + hh;
        float bodyH = h - hh - fh;
        g.hline(x, bodyY, w, Colors.withAlpha(Colors.BONE, 0.07f));
        g.hline(x, y + h - fh, w, Colors.withAlpha(Colors.BONE, 0.06f));
        g.vline(x + railW, bodyY, bodyH, Colors.withAlpha(Colors.BONE, 0.06f));

        header(g, x, y, w, hh);
        boolean searching = !query.isEmpty();
        rail.draw(ui, g, x, bodyY, railW, bodyH, searching ? null : category, counts, SpaceSwitch.restricted(all), inWorld(),
                pickCategory);

        float cx = x + railW + 12f;
        float cw = w - railW - inspW - 12f - 14f;
        float cy = bodyY + 11f;
        centerTitle(g, cx, cy, cw, searching);
        float titleH = 24f;
        float tileH = Math.max(44f, Math.min(58f, h * 0.126f));
        list.render(ui, g, cx, cy + titleH, cw, bodyY + bodyH - 10f - (cy + titleH), tileH, keyboard && focus == Focus.TILES,
                scale.toGui, shiftY, this);

        float ix = x + w - inspW;
        inspector.render(ui, g, ix, bodyY + 11f, inspW - 12f, bodyH - 21f, keyboard && focus == Focus.INSPECTOR, scale.toGui,
                shiftY, this);

        footer(g, x, y + h - fh, w, fh);
        g.popAlpha();
        g.flush();
        m.pop();

        if (p > 0.01f) {
            g.pushAlpha(p);
            float tw = Txt.width(g, peekHint, Txt.SMALL);
            float pw = tw + 26f;
            float px = (uw - pw) / 2f;
            float py = uh - 34f;
            g.round(px, py, pw, 20f, 6f, Colors.withAlpha(Colors.NIGHT, 0.72f));
            Txt.draw(g, peekHint, px + 13f, py + (20f - Txt.height(g, Txt.SMALL)) / 2f, Txt.SMALL, Colors.DUST);
            g.popAlpha();
        }
    }

    private void header(Gfx g, float x, float y, float w, float h) {
        float cy = y + h / 2f;
        float lx = x + 13f;
        Brand.emblem(g, lx + 7f, cy, 7f);
        lx += 14f + 8f;
        float ts = 1.07f;
        Txt.draw(g, Family.DISPLAY, titleText, lx, cy - Txt.height(g, ts, Family.DISPLAY) / 2f, ts, Colors.BONE, Weight.SEMIBOLD, false);
        lx += Txt.width(g, Family.DISPLAY, titleText, ts, Weight.SEMIBOLD) + 11f;

        // right to left: close, undo, accents, config
        float rx = x + w - 11f;
        float bs = 20f;
        rx -= bs;
        W.close(ui, g, "pult#close", rx, cy - bs / 2f, bs, Icon.CLOSE, this::close);
        rx -= bs + 3f;
        boolean canUndo = !UNDO.isEmpty();
        g.pushAlpha(canUndo ? 1f : 0.4f);
        W.icon(ui, g, "pult#undo", rx, cy - bs / 2f, bs, Icon.UNDO, false, this::undoLast);
        g.popAlpha();
        rx -= 8f;
        ThemeAccent[] themes = ThemeAccent.values();
        float sw = 9.6f;
        float sg = 4f;
        float swTotal = themes.length * sw + (themes.length - 1) * sg;
        rx -= swTotal;
        for (int i = 0; i < themes.length; i++) {
            ThemeAccent t = themes[i];
            float scx = rx + i * (sw + sg) + sw / 2f;
            String id = "pult#accent#" + i;
            float hv = ui.hover(id);
            if (t == ThemeAccent.active()) {
                g.ring(scx, cy, sw / 2f + 2.2f, g.px() * 1.5f, t.argb);
            }
            g.circle(scx, cy, sw / 2f - 0.4f + 0.6f * hv, t.argb);
            ui.click(id, scx - sw / 2f - 1.5f, cy - sw / 2f - 2f, sw + 3f, sw + 4f, accentActions[i]);
        }
        rx -= 10f;
        configState();
        float labelW = Txt.width(g, configLabel, Txt.SMALL);
        String name = Txt.fit(g, configName, Txt.SMALL, CHIP_NAME_W, Weight.SEMIBOLD);
        float nameW = Txt.width(g, name, Txt.SMALL, Weight.SEMIBOLD);
        float markW = configModified ? 9f + Txt.width(g, modifiedMark, Txt.SMALL) : 0f;
        chipW = 8f + labelW + 5f + nameW + markW + 6f + 8f + 7f;
        chipX = rx - chipW;
        float chH = 22f;
        chipY = cy - chH / 2f;
        float hv = ui.hover("pult#config");
        boolean openNow = popoverOpen(configs);
        g.round(chipX, chipY, chipW, chH, 6f, Colors.withAlpha(Colors.BONE, 0.05f + 0.04f * Math.max(hv, openNow ? 1f : 0f)));
        float ty = cy - Txt.height(g, Txt.SMALL) / 2f;
        Txt.draw(g, configLabel, chipX + 8f, ty, Txt.SMALL, Colors.ASH);
        float nx = chipX + 8f + labelW + 5f;
        Txt.draw(g, name, nx, ty, Txt.SMALL, Colors.BONE, Weight.SEMIBOLD);
        if (configModified) {
            // the loaded config is no longer what the live state is: a dot of the accent and «изменён»
            g.circle(nx + nameW + 5f, cy, 1.6f, ThemeAccent.current());
            Txt.draw(g, modifiedMark, nx + nameW + 9f, ty, Txt.SMALL, Colors.DUST);
        }
        Icons.draw(g, Icon.CHEVRON_DOWN, chipX + chipW - 11f, cy, 8f, Colors.DUST);
        ui.click("pult#config", chipX, chipY, chipW, chH, toggleConfigs);

        float searchX = lx;
        float searchW = Math.min(252f, chipX - 12f - searchX);
        if (searchW > 60f) {
            SearchField.draw(g, searchX, cy - 11.5f, searchW, 23f, query,
                    Txt.fit(g, searchHint, Txt.SMALL, searchW - 26f));
        }
    }

    /** Name of the loaded config and whether the live state left it; compared twice a second, not every frame. */
    private void configState() {
        if (Motion.millis() - configCheckedAt < CONFIG_CHECK_MS) {
            return;
        }
        configCheckedAt = Motion.millis();
        var lib = PhaseCoreClient.get().configs();
        var active = lib.active();
        configName = active.map(ConfigsPopover::title).orElseGet(() -> Txt.tr("phase-core.pult.config.own"));
        configModified = active.isPresent() && lib.modified();
    }

    private void centerTitle(Gfx g, float x, float y, float w, boolean searching) {
        String title;
        String note;
        if (searching) {
            int n = list.size();
            if (n != resultsCount) {
                resultsCount = n;
                categoryTitle = Txt.tr("phase-core.pult.results");
                categoryNote = Txt.tr("phase-core.pult.results_count", n);
            }
        } else if (categoryTitle.isEmpty() || resultsCount != -2 - category.ordinal()) {
            resultsCount = -2 - category.ordinal();
            categoryTitle = Txt.tr(category.translationKey());
            categoryNote = Txt.tr(category.hintKey());
        }
        title = categoryTitle;
        note = categoryNote;
        float ts = 1.43f;
        float th = Txt.height(g, ts, Family.DISPLAY);
        Txt.draw(g, Family.DISPLAY, title, x, y, ts, Colors.BONE, Weight.SEMIBOLD, false);
        float tw = Txt.width(g, Family.DISPLAY, title, ts, Weight.SEMIBOLD);
        float nx = x + tw + 8f;
        if (nx < x + w - 30f) {
            Txt.draw(g, Txt.fit(g, note, Txt.SMALL, x + w - nx), nx, y + th - Txt.height(g, Txt.SMALL), Txt.SMALL, Colors.ASH);
        }
    }

    private void footer(Gfx g, float x, float y, float w, float h) {
        float cy = y + h / 2f;
        float fx = x + 13f;
        fx = hintChip(g, fx, cy, "Alt", footer[0]) + 11f;
        fx = hintChip(g, fx, cy, "Ctrl Z", footer[1]) + 11f;
        fx = hintChip(g, fx, cy, footer[5], footer[2]) + 11f;

        float rx = x + w - 13f;
        String scaleText = inspector.scaleText();
        if (!scaleText.equals(scaleShown)) {
            scaleShown = scaleText;
            scaleFooter = Txt.tr("phase-core.pult.scale", scaleText);
        }
        rx = link(g, rx, cy, "pult#scale", scaleFooter, true, openScale) - 11f;
        boolean hands = Features.viewModel != null && Features.viewModel.editorReady();
        rx = link(g, rx, cy, "pult#hands", footer[4], hands, openHands) - 11f;
        link(g, rx, cy, "pult#hud", footer[3], true, openHud);
    }

    private void selectPage(SystemPage page) {
        for (ModuleList.Tile t : tiles(ModuleCategory.SYSTEM)) {
            if (t.page == page) {
                select(t);
            }
        }
    }

    /** A key cap in mono and what it does; returns the right edge. */
    private float hintChip(Gfx g, float x, float cy, String key, String text) {
        float ks = 0.75f;
        float kw = Txt.monoWidth(g, key, ks) + 7f;
        float kh = 12f;
        g.round(x, cy - kh / 2f, kw, kh, 3f, Colors.withAlpha(Colors.BONE, 0.07f));
        Txt.mono(g, key, x + 3.5f, cy - Txt.height(g, ks, Family.MONO) / 2f, ks, Colors.DUST);
        float tx = x + kw + 5f;
        Txt.draw(g, text, tx, cy - Txt.height(g, Txt.SMALL) / 2f, Txt.SMALL, Colors.ASH);
        return tx + Txt.width(g, text, Txt.SMALL);
    }

    /** A text link in the footer, laid out from the right; returns its left edge. */
    private float link(Gfx g, float right, float cy, String id, String text, boolean enabled, Runnable action) {
        float tw = Txt.width(g, text, Txt.SMALL, Weight.MEDIUM);
        float lx = right - tw;
        float hv = enabled ? ui.hover(id) : 0f;
        int color = enabled ? Colors.lerp(Colors.DUST, Colors.BONE, hv) : Colors.withAlpha(Colors.ASH, 0.55f);
        Txt.draw(g, text, lx, cy - Txt.height(g, Txt.SMALL) / 2f, Txt.SMALL, color, Weight.MEDIUM);
        if (enabled) {
            ui.click(id, lx - 3f, cy - 8f, tw + 6f, 16f, action);
        }
        return lx;
    }

    // ---- actions ---------------------------------------------------------------------------------

    private void pickAccent(ThemeAccent theme) {
        ThemeAccent before = ThemeAccent.active();
        if (before == theme) {
            return;
        }
        UNDO.push(Txt.tr("phase-core.pult.undo.accent"), () -> setAccent(before));
        setAccent(theme);
    }

    private static void setAccent(ThemeAccent theme) {
        PhaseCoreClient.get().setAccent(theme);
    }

    private void undoLast() {
        UndoStack.Entry e = UNDO.undo();
        if (e != null) {
            toast(Txt.tr("phase-core.pult.undone", e.label()));
            configCheckedAt = -1e9;
        }
    }

    // ---- input -----------------------------------------------------------------------------------

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (peek.get() > 0.5f) {
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (inspector.captureKey(keyCode, scanCode)) {
            return true;
        }
        if (popoverOpen(configs) && keyCode != GLFW.GLFW_KEY_ESCAPE && configs.key(keyCode, modifiers)) {
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    protected boolean onKey(int keyCode, int scanCode, int modifiers) {
        boolean ctrl = (modifiers & GLFW.GLFW_MOD_CONTROL) != 0;
        swallowSpace = false;
        if (ctrl && keyCode == GLFW.GLFW_KEY_Z) {
            undoLast();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            if (!query.isEmpty()) {
                search("");
            } else {
                close();
            }
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_BACKSPACE) {
            if (!query.isEmpty()) {
                search(SearchField.erase(query, ctrl));
            }
            return true;
        }
        // while a search is typed the key is just a shift key
        if (query.isEmpty() && PhaseKeys.modules.matchesKey(keyCode, scanCode)) {
            close();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_TAB) {
            keyboard = true;
            if (focus == Focus.TILES && inspector.hasRows()) {
                focus = Focus.INSPECTOR;
                inspector.enter();
            } else {
                focus = Focus.TILES;
            }
            return true;
        }
        if (focus == Focus.INSPECTOR) {
            if (keyCode == GLFW.GLFW_KEY_SPACE && !query.isEmpty()) {
                return false;
            }
            if (inspector.key(keyCode)) {
                keyboard = true;
                swallowSpace = keyCode == GLFW.GLFW_KEY_SPACE;
                return true;
            }
            return false;
        }
        switch (keyCode) {
            case GLFW.GLFW_KEY_LEFT, GLFW.GLFW_KEY_RIGHT, GLFW.GLFW_KEY_UP, GLFW.GLFW_KEY_DOWN -> {
                keyboard = true;
                int dx = keyCode == GLFW.GLFW_KEY_LEFT ? -1 : keyCode == GLFW.GLFW_KEY_RIGHT ? 1 : 0;
                int dy = keyCode == GLFW.GLFW_KEY_UP ? -1 : keyCode == GLFW.GLFW_KEY_DOWN ? 1 : 0;
                if (list.move(dx, dy)) {
                    showSelected(null);
                }
                return true;
            }
            case GLFW.GLFW_KEY_SPACE, GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> {
                if (keyCode == GLFW.GLFW_KEY_SPACE && !query.isEmpty()) {
                    return false;
                }
                keyboard = true;
                swallowSpace = keyCode == GLFW.GLFW_KEY_SPACE;
                ModuleList.Tile t = list.selected();
                if (t != null && t.module != null) {
                    toggle(t);
                    keyboard = true;
                } else if (t != null && inspector.hasRows()) {
                    focus = Focus.INSPECTOR;
                    inspector.enter();
                }
                return true;
            }
            default -> {
                return false;
            }
        }
    }

    @Override
    protected boolean onChar(char chr) {
        if (popoverOpen(configs) && configs.type(chr)) {
            return true;
        }
        if (inspector.capturing()) {
            inspector.type(chr);
            return true;
        }
        if (swallowSpace && chr == ' ') {
            swallowSpace = false;
            return true;
        }
        if (Character.isISOControl(chr) || query.isEmpty() && Character.isWhitespace(chr) || query.length() >= SearchField.MAX) {
            return false;
        }
        search(query + chr);
        return true;
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return false;
    }

    // ---- configs ---------------------------------------------------------------------------------

    @Override
    public float anchorRight() {
        return chipX + chipW;
    }

    @Override
    public float anchorBottom() {
        return chipY + 22f + shiftY;
    }

    @Override
    public void configChanged() {
        configCheckedAt = -1e9;
    }
}
