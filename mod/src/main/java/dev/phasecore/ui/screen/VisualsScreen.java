package dev.phasecore.ui.screen;

import com.mojang.blaze3d.platform.InputConstants;
import dev.phasecore.Features;
import dev.phasecore.PhaseCoreClient;
import dev.phasecore.Support;
import dev.phasecore.combat.FriendList;
import dev.phasecore.combat.ShadowPass;
import dev.phasecore.compat.GameCompat;
import dev.phasecore.compat.GuiPose;
import dev.phasecore.compat.Keys;
import dev.phasecore.config.PhaseConfig;
import dev.phasecore.hud.HudElement;
import dev.phasecore.hud.HudLook;
import dev.phasecore.hud.HudStyle;
import dev.phasecore.module.ActionKeyModule;
import dev.phasecore.module.Editable;
import dev.phasecore.module.Module;
import dev.phasecore.module.ModuleCategory;
import dev.phasecore.module.ModuleIds;
import dev.phasecore.module.UndoStack;
import dev.phasecore.module.setting.BoolSetting;
import dev.phasecore.module.setting.ChoiceSetting;
import dev.phasecore.module.setting.ColorSetting;
import dev.phasecore.module.setting.FloatSetting;
import dev.phasecore.module.setting.KeySetting;
import dev.phasecore.module.setting.Setting;
import dev.phasecore.module.setting.TextSetting;
import dev.phasecore.skin.LocalSkin;
import dev.phasecore.sync.LanguageSync;
import dev.phasecore.sync.LauncherSync;
import dev.phasecore.ui.KeyLabels;
import dev.phasecore.ui.Ui;
import dev.phasecore.ui.W;
import dev.phasecore.ui.core.Anim;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.core.Motion;
import dev.phasecore.ui.core.ThemeAccent;
import dev.phasecore.ui.player.PlayerPreview;
import dev.phasecore.ui.player.PreviewDrag;
import dev.phasecore.ui.render.Controls;
import dev.phasecore.ui.render.FontTiers.Family;
import dev.phasecore.ui.render.FontTiers.Weight;
import dev.phasecore.ui.render.Gfx;
import dev.phasecore.ui.render.Icons;
import dev.phasecore.ui.render.Icons.Icon;
import dev.phasecore.ui.render.Txt;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.multiplayer.PlayerInfo;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The inspector of the Pult, on its right side. On top a small screen with the live view of the selected tile: the
 * player model for Combat and Character (with the module's own card or frame where it has one), the HUD widget
 * itself for Interface, a note about looking at the world through Alt for World and Utilities. Below it the name,
 * what the module does and its settings, each with a reset; a right click on a row resets it too.
 */
final class VisualsScreen {
    /** What the inspector asks of the Pult. */
    interface Host {
        UndoStack undo();

        void toast(String text);

        boolean inWorld();

        void go(net.minecraft.client.gui.screens.Screen screen);

        net.minecraft.client.gui.screens.Screen self();
    }

    private enum Kind { SETTING, SCALE, KEY, ACTION_KEY, EDITOR, ACCENT, HUD_LOOK, HUD_PLATE, HUD_OPACITY, HUD_COLOR, UI_SCALE, MOTION, LANGUAGE, SERVER, NOTE,
        FRIEND_ADD, FRIEND, SOUND_FOLDER, DONATE }

    static final float ROW_H = 26f;
    private static final float LABEL = 0.95f;
    private static final float SLIDER_W = 70f;
    private static final float RESET = 14f;
    private static final float[] UI_SCALES = {0f, 0.875f, 1f, 1.25f};
    private static final float VALUE = 0.82f;

    /** One line of the settings list; actions are made once, so drawing a frame allocates nothing for them. */
    private final class Row {
        final Kind kind;
        final Setting<?> setting;
        final Module module;
        final HudElement element;
        final int index;
        final String id;
        final String resetId;
        final Runnable onReset;
        final Runnable onClick;
        final Ui.Drag drag;
        String label = "";
        String fitLabel = "";
        float fitW = -1f;
        int epoch = -1;
        float sliderX;
        float sliderW;
        String[] options;
        float[] optionW;
        String value = "";
        Object valueOf;
        float shown = Float.NaN;
        int code = Integer.MIN_VALUE;

        Row(Kind kind, Module module, Setting<?> setting, HudElement element, int index) {
            this.kind = kind;
            this.module = module;
            this.setting = setting;
            this.element = element;
            this.index = index;
            String key = kind.name() + "#" + (module != null ? module.id() : "") + "#" + (setting != null ? setting.id() : "")
                    + "#" + (element != null ? element.id() : "") + "#" + index;
            this.id = "row#" + key;
            this.resetId = id + "#reset";
            this.onReset = () -> reset(this);
            this.onClick = () -> activate(this);
            this.drag = new Ui.Drag() {
                @Override
                public void drag(float x, float y) {
                    slide(Row.this, (x - sliderX) / Math.max(1f, sliderW));
                }

                @Override
                public void release(float x, float y) {
                    dragging = null;
                }
            };
        }
    }

    private final PlayerPreview preview = new PlayerPreview(-22f);
    private final PreviewDrag previewDrag = new PreviewDrag(preview);
    private final Map<Object, List<Row>> rowsOf = new HashMap<>();
    private final List<Row> visible = new ArrayList<>();
    private final List<Row> serverRows = new ArrayList<>();
    private final List<Setting<?>> scratch = new ArrayList<>();
    private Host host;
    private Module module;
    private SystemPage page;
    private Setting<?> highlight;
    private Row capturing;
    private Row dragging;
    private int focus = -1;
    private boolean revealFocus;
    private float scroll;
    private final Anim scrollAnim = Anim.move(0f, 220f);
    private float maxScroll;
    private List<String> longLines = List.of();
    private Object longFor;
    private int longEpoch = -1;
    private float longW = -1f;
    private String title = "";
    private String stateLabel = "";
    private int stateKey = Integer.MIN_VALUE;
    private int stateEpoch = -1;
    private String resetLabel = "";
    private int labelsEpoch = -1;
    private String[] hint = new String[0];
    private int hintKey = Integer.MIN_VALUE;
    private int hintEpoch = -1;
    private float hintW = -1f;
    private int serverEpoch = -1;
    private int serverCount = -1;
    private final List<Row> friendRows = new ArrayList<>();
    private int friendVersion = -1;
    private int friendEpoch = -1;
    /** The nick field of the friends list has the keyboard. */
    private boolean typing;
    private String nick = "";
    private final CombatPreview combat = new CombatPreview();
    private final CharacterPreview character = new CharacterPreview();
    /** The note under the hands while a shader pack is on: only the tint works then. */
    private Row shaderNote;

    void show(Module m, SystemPage p, Setting<?> found) {
        if (m == module && p == page) {
            highlight = found != null ? found : highlight;
            return;
        }
        module = m;
        page = p;
        highlight = found;
        capturing = null;
        typing = false;
        dragging = null;
        focus = -1;
        scroll = 0f;
        scrollAnim.snap(0f);
    }

    Module module() {
        return module;
    }

    /** A key row waits for a key, or the nick field takes the typing. */
    boolean capturing() {
        return capturing != null || typing;
    }

    // ---- rows ------------------------------------------------------------------------------------

    private List<Row> allRows() {
        Object key = module != null ? module : page;
        List<Row> rows = rowsOf.get(key);
        if (rows == null) {
            rows = new ArrayList<>();
            if (module != null) {
                if (module instanceof Editable) {
                    rows.add(new Row(Kind.EDITOR, module, null, null, 0));
                }
                for (Setting<?> s : module.settings()) {
                    rows.add(new Row(Kind.SETTING, module, s, null, 0));
                }
                for (HudElement e : module.hudElements()) {
                    rows.add(new Row(Kind.SCALE, module, e.scale, e, 0));
                }
                if (module instanceof ActionKeyModule) {
                    rows.add(new Row(Kind.ACTION_KEY, module, null, null, 0));
                } else if (module.toggleKey() != null) {
                    rows.add(new Row(Kind.KEY, module, module.toggleKey(), null, 0));
                }
                if (module == Features.hitSounds) {
                    rows.add(new Row(Kind.SOUND_FOLDER, module, null, null, 0));
                }
                if (module == Features.friends) {
                    rows.add(new Row(Kind.FRIEND_ADD, module, null, null, 0));
                }
            } else if (page != null) {
                switch (page) {
                    case ACCENT -> {
                        for (int i = 0; i < ThemeAccent.values().length; i++) {
                            rows.add(new Row(Kind.ACCENT, null, null, null, i));
                        }
                    }
                    case HUD_STYLE -> {
                        rows.add(new Row(Kind.HUD_LOOK, null, null, null, 0));
                        rows.add(new Row(Kind.HUD_PLATE, null, null, null, 0));
                        rows.add(new Row(Kind.HUD_OPACITY, null, null, null, 0));
                        rows.add(new Row(Kind.HUD_COLOR, null, null, null, 0));
                    }
                    case SCALE -> {
                        rows.add(new Row(Kind.UI_SCALE, null, null, null, 0));
                        rows.add(new Row(Kind.MOTION, null, null, null, 0));
                    }
                    case LANGUAGE -> rows.add(new Row(Kind.LANGUAGE, null, null, null, 0));
                    case SERVER -> {
                    }
                    case SUPPORT -> rows.add(new Row(Kind.DONATE, null, null, null, 0));
                }
            }
            rowsOf.put(key, rows);
        }
        return rows;
    }

    /** Rows shown now: hidden sub-options drop out, the server page lists what is limited at the moment. */
    private void collect() {
        visible.clear();
        if (page == SystemPage.SERVER) {
            server();
            visible.addAll(serverRows);
            return;
        }
        for (Row r : allRows()) {
            if (r.kind != Kind.SETTING || r.setting.visible()) {
                visible.add(r);
            }
        }
        if (module != null && module == Features.friends) {
            visible.addAll(friendRows());
        }
        if (module != null && module == Features.viewModel && ShadowPass.shaderPackInUse()) {
            visible.add(shaderNote());
        }
    }

    private Row shaderNote() {
        if (shaderNote == null) {
            shaderNote = new Row(Kind.NOTE, module, null, null, 2);
        }
        if (shaderNote.epoch != Txt.epoch()) {
            shaderNote.label = Txt.tr("phase-core.hand.shaders_tint_only");
            shaderNote.fitW = -1f;
            shaderNote.epoch = Txt.epoch();
        }
        return shaderNote;
    }

    /** One row per friend, rebuilt when the list changes; a short note while it is empty. */
    private List<Row> friendRows() {
        FriendList list = Features.friends.list();
        if (list.version() != friendVersion || friendEpoch != Txt.epoch()) {
            friendVersion = list.version();
            friendEpoch = Txt.epoch();
            friendRows.clear();
            int i = 0;
            for (FriendList.Entry e : list.entries()) {
                Row r = new Row(Kind.FRIEND, module, null, null, i++);
                r.label = e.name;
                r.value = e.uuid == null ? "" : e.uuid;
                r.epoch = Txt.epoch();
                friendRows.add(r);
            }
            if (friendRows.isEmpty()) {
                Row r = new Row(Kind.NOTE, module, null, null, 1);
                r.label = Txt.tr("phase-core.friends.empty");
                r.epoch = Txt.epoch();
                friendRows.add(r);
            }
        }
        return friendRows;
    }

    private void server() {
        int count = SpaceSwitch.restricted(all()) * 2 + (host.inWorld() ? 1 : 0);
        if (count == serverCount && serverEpoch == Txt.epoch() && !serverRows.isEmpty()) {
            return;
        }
        serverCount = count;
        serverEpoch = Txt.epoch();
        serverRows.clear();
        int i = 0;
        for (Module m : all()) {
            if (SpaceSwitch.byServer(m.blocked())) {
                Row r = new Row(Kind.SERVER, m, null, null, i++);
                r.label = Txt.tr(m.nameKey());
                r.value = Txt.tr(m.blocked().translationKey());
                r.epoch = Txt.epoch();
                serverRows.add(r);
            }
            for (Setting<?> s : m.settings()) {
                if (SpaceSwitch.byServer(s.blocked())) {
                    Row r = new Row(Kind.SERVER, m, s, null, i++);
                    r.label = Txt.tr(m.nameKey()) + ": " + Txt.tr(s.nameKey());
                    r.value = Txt.tr(s.blocked().translationKey());
                    r.epoch = Txt.epoch();
                    serverRows.add(r);
                }
            }
        }
        if (serverRows.isEmpty()) {
            Row r = new Row(Kind.NOTE, null, null, null, 0);
            r.label = Txt.tr(host.inWorld() ? "phase-core.pult.server.none" : "phase-core.pult.server.menu");
            r.epoch = Txt.epoch();
            serverRows.add(r);
        }
    }

    private static boolean interactive(Row r) {
        return r.kind != Kind.SERVER && r.kind != Kind.NOTE;
    }

    private static PhaseCoreClient core() {
        return PhaseCoreClient.get();
    }

    private static dev.phasecore.module.ModuleManager modules() {
        return core().modules();
    }

    private static PhaseConfig config() {
        return core().config().data();
    }

    private static List<HudStyle> styles;
    private static List<Module> modulesList;

    /** Styles of every HUD widget; widgets are made once at start, so the list is too. */
    private static List<HudStyle> styles() {
        if (styles == null) {
            List<HudStyle> list = new ArrayList<>();
            for (HudElement e : core().hud().elements()) {
                if (!list.contains(e.style())) {
                    list.add(e.style());
                }
            }
            styles = List.copyOf(list);
        }
        return styles;
    }

    private static List<Module> all() {
        if (modulesList == null) {
            modulesList = modules().all();
        }
        return modulesList;
    }

    // ---- drawing ---------------------------------------------------------------------------------

    void render(Ui ui, Gfx g, float x, float y, float w, float h, boolean focused, float toGui, float shiftY, Host host) {
        this.host = host;
        if (module == null && page == null) {
            return;
        }
        float stageH = Math.max(96f, Math.min(210f, h * 0.49f));
        stage(ui, g, x, y, w, stageH);
        float cy = y + stageH + 10f;
        if (labelsEpoch != Txt.epoch()) {
            labelsEpoch = Txt.epoch();
            resetLabel = Txt.tr("phase-core.pult.reset_module");
            longFor = null;
        }
        Object key = module != null ? module : page;
        if (longFor != key || longEpoch != Txt.epoch() || Math.abs(longW - w) > 0.01f) {
            longFor = key;
            longEpoch = Txt.epoch();
            longW = w;
            title = Txt.tr(module != null ? module.nameKey() : page.nameKey());
            String about = Txt.tr(module != null ? module.longKey() : page.longKey());
            longLines = Txt.wrap(g, about, Txt.SMALL, w, h < 330f ? 3 : 4);
            title = Txt.fit(g, Family.DISPLAY, title, 1.29f, w, Weight.SEMIBOLD);
        }
        Txt.draw(g, Family.DISPLAY, title, x, cy, 1.29f, Colors.BONE, Weight.SEMIBOLD, false);
        cy += Txt.height(g, 1.29f, Family.DISPLAY) + 7f;
        for (String line : longLines) {
            Txt.draw(g, line, x, cy, Txt.SMALL, Colors.DUST);
            cy += 11f;
        }
        cy += 3f;
        settings(ui, g, x, cy, w, y + h - cy, focused, toGui, shiftY);
    }

    private void settings(Ui ui, Gfx g, float x, float y, float w, float h, boolean focused, float toGui, float shiftY) {
        collect();
        boolean resettable = module != null && !scratchSettings().isEmpty();
        float content = visible.size() * ROW_H + (resettable ? 10f + 20f : 0f);
        maxScroll = Math.max(0f, content - h);
        if (focus >= visible.size()) {
            focus = visible.size() - 1;
        }
        if (revealFocus && focus >= 0) {
            revealFocus = false;
            float top = focus * ROW_H;
            if (top < scroll) {
                scroll = top;
            } else if (top + ROW_H > scroll + h) {
                scroll = top + ROW_H - h;
            }
        }
        scroll = Math.max(0f, Math.min(maxScroll, scroll));
        scrollAnim.set(scroll);
        ui.scroll("insp#scroll", x, y, w, h, amount -> {
            if (maxScroll <= 0f) {
                return false;
            }
            scroll = Math.max(0f, Math.min(maxScroll, scroll - amount * 26f));
            return true;
        });
        float sy = g.snap(scrollAnim.get());
        boolean clip = maxScroll > 0f;
        if (clip) {
            g.scissor(x - 3f, y, w + 6f, h, toGui, 0f, shiftY);
        }
        float ry = y - sy;
        for (int i = 0; i < visible.size(); i++) {
            Row r = visible.get(i);
            if (ry + ROW_H >= y && ry <= y + h) {
                row(ui, g, r, x, ry, w, focused && i == focus, y, h);
            }
            ry += ROW_H;
        }
        if (resettable) {
            ry += 10f;
            if (ry + 20f >= y && ry <= y + h) {
                resetModule(ui, g, x, ry, w);
            }
        }
        if (clip) {
            g.endScissor();
            float bar = Math.max(16f, h * h / content);
            float by = y + (h - bar) * (sy / maxScroll);
            g.round(x + w + 4f, by, 2f, bar, 1f, Colors.withAlpha(Colors.BONE, 0.16f));
        }
    }

    /** Settings the module reset brings back: everything but the keys. */
    private List<Setting<?>> scratchSettings() {
        scratch.clear();
        if (module != null) {
            scratch.addAll(module.settings());
            for (HudElement e : module.hudElements()) {
                scratch.add(e.scale);
            }
        }
        return scratch;
    }

    private void resetModule(Ui ui, Gfx g, float x, float y, float w) {
        boolean any = false;
        for (Setting<?> s : scratchSettings()) {
            any |= !isDefault(s);
        }
        String id = "insp#reset_module";
        float hv = any ? ui.hover(id) : 0f;
        float bw = Txt.width(g, resetLabel, Txt.SMALL, Weight.MEDIUM) + 26f;
        g.pushAlpha(any ? 1f : 0.45f);
        g.round(x, y, bw, 20f, 5f, Colors.withAlpha(Colors.BONE, 0.05f + 0.04f * hv));
        g.stroke(x, y, bw, 20f, 5f, g.px(), Colors.withAlpha(Colors.BONE, 0.10f + 0.08f * hv));
        int c = Colors.lerp(Colors.DUST, Colors.BONE, hv);
        Icons.draw(g, Icon.RESET, x + 10f, y + 10f, 9f, c);
        Txt.draw(g, resetLabel, x + 18f, y + (20f - Txt.height(g, Txt.SMALL)) / 2f, Txt.SMALL, c, Weight.MEDIUM);
        g.popAlpha();
        if (any) {
            ui.click(id, x, y, bw, 20f, this::resetAll);
        }
    }

    private void resetAll() {
        List<Setting<?>> list = new ArrayList<>(scratchSettings());
        host.undo().settings(Txt.tr("phase-core.pult.undo.reset", Txt.tr(module.nameKey())), list);
        for (Setting<?> s : list) {
            s.reset();
        }
    }

    private static boolean isDefault(Setting<?> s) {
        return s.get().equals(s.defaultValue());
    }

    /** Translated label and option names, once per language. */
    private void translate(Row r) {
        if (r.epoch != Txt.epoch()) {
            r.epoch = Txt.epoch();
            r.fitW = -1f;
            r.options = null;
            r.optionW = null;
            r.code = Integer.MIN_VALUE;
            r.valueOf = null;
            r.shown = Float.NaN;
            r.label = switch (r.kind) {
                case SETTING, SCALE -> Txt.tr(r.setting.nameKey());
                case KEY -> Txt.tr("phase-core.setting.toggle_key");
                case ACTION_KEY -> Txt.tr("phase-core.setting.action_key");
                case EDITOR -> Txt.tr(((Editable) r.module).editorKey());
                case ACCENT -> Txt.tr(ThemeAccent.values()[r.index].nameKey());
                case HUD_LOOK -> Txt.tr("phase-core.pult.hud.look");
                case HUD_PLATE -> Txt.tr("phase-core.pult.hud.plate");
                case HUD_OPACITY -> Txt.tr("phase-core.pult.hud.opacity");
                case HUD_COLOR -> Txt.tr("phase-core.pult.hud.accent");
                case UI_SCALE -> Txt.tr("phase-core.settings.ui_scale");
                case MOTION -> Txt.tr("phase-core.settings.reduced_motion");
                case LANGUAGE -> Txt.tr("phase-core.settings.language");
                case SOUND_FOLDER -> Txt.tr("phase-core.sounds.folder");
                case DONATE -> Txt.tr("phase-core.support.browser");
                default -> r.label;
            };
        }
    }

    private void fitLabel(Gfx g, Row r, float width) {
        if (Math.abs(r.fitW - width) > 0.01f) {
            r.fitW = width;
            r.fitLabel = Txt.fit(g, r.label, LABEL, width);
        }
    }

    private void row(Ui ui, Gfx g, Row r, float x, float y, float w, boolean focused, float clipY, float clipH) {
        translate(r);
        g.hline(x, y, w, Colors.withAlpha(Colors.BONE, 0.06f));
        if (r.setting != null && r.setting == highlight) {
            g.round(x - 4f, y + 2f, w + 8f, ROW_H - 4f, 5f, Colors.withAlpha(ThemeAccent.current(), 0.08f));
        }
        if (focused) {
            g.stroke(x - 4f, y + 2f, w + 8f, ROW_H - 4f, 5f, g.px(), Colors.withAlpha(ThemeAccent.current(), 0.55f));
        }
        boolean visibleRow = y >= clipY - 1f && y + ROW_H <= clipY + clipH + 1f;
        float right = x + w;
        boolean resettable = r.kind == Kind.SETTING || r.kind == Kind.SCALE || r.kind == Kind.KEY || r.kind == Kind.ACTION_KEY
                || r.kind == Kind.HUD_LOOK || r.kind == Kind.HUD_PLATE || r.kind == Kind.HUD_OPACITY || r.kind == Kind.HUD_COLOR || r.kind == Kind.UI_SCALE
                || r.kind == Kind.MOTION;
        if (resettable) {
            right -= RESET + 4f;
            boolean atDefault = atDefault(r);
            float hv = atDefault ? 0f : ui.hover(r.resetId);
            float rx = x + w - RESET;
            float ryy = y + (ROW_H - RESET) / 2f;
            if (hv > 0.01f) {
                g.round(rx, ryy, RESET, RESET, 4f, Colors.withAlpha(Colors.BONE, 0.07f * hv));
            }
            Icons.draw(g, Icon.RESET, rx + RESET / 2f, ryy + RESET / 2f, 9f,
                    atDefault ? Colors.withAlpha(Colors.ASH, 0.45f) : Colors.lerp(Colors.ASH, Colors.BONE, hv));
            if (!atDefault && visibleRow) {
                ui.click(r.resetId, rx, ryy, RESET, RESET, r.onReset);
            }
        }
        float cy = y + ROW_H / 2f;
        switch (r.kind) {
            case SERVER -> {
                Icons.draw(g, Icon.LOCK, x + 4f, cy, 8.5f, Colors.DANGER_TEXT);
                float vw = Math.min(w * 0.45f, Txt.width(g, r.value, Txt.SMALL));
                if (Math.abs(r.fitW - w) > 0.01f) {
                    r.fitW = w;
                    r.fitLabel = Txt.fit(g, r.label, LABEL, w - vw - 20f);
                    r.valueOf = Txt.fit(g, r.value, Txt.SMALL, vw);
                }
                Txt.draw(g, r.fitLabel, x + 12f, cy - Txt.height(g, LABEL) / 2f, LABEL, Colors.BONE);
                Txt.draw(g, (String) r.valueOf, x + w - vw, cy - Txt.height(g, Txt.SMALL) / 2f, Txt.SMALL, Colors.DUST);
                return;
            }
            case NOTE -> {
                fitLabel(g, r, w);
                Txt.draw(g, r.fitLabel, x, cy - Txt.height(g, LABEL) / 2f, LABEL, Colors.DUST);
                return;
            }
            case FRIEND_ADD -> {
                friendField(ui, g, r, x, cy, w, visibleRow);
                return;
            }
            case FRIEND -> {
                friend(ui, g, r, x, cy, w, visibleRow);
                return;
            }
            default -> {
            }
        }
        BoolSetting held = r.setting instanceof BoolSetting b && b.blocked() != null ? b : null;
        float controlW = control(ui, g, r, x, y, right, cy, held, visibleRow, true);
        float labelX = x;
        if (r.kind == Kind.ACCENT) {
            ThemeAccent theme = ThemeAccent.values()[r.index];
            g.circle(x + 5f, cy, 4.2f, theme.argb);
            if (theme == ThemeAccent.active()) {
                g.ring(x + 5f, cy, 6.2f, g.px() * 1.5f, theme.argb);
            }
            labelX += 16f;
        }
        if (held != null) {
            Icons.draw(g, Icon.LOCK, labelX + 4f, cy, 8.5f, Colors.DANGER_TEXT);
            labelX += 11f;
        }
        fitLabel(g, r, right - controlW - 8f - labelX);
        Txt.draw(g, r.fitLabel, labelX, cy - Txt.height(g, LABEL) / 2f, LABEL, held != null ? Colors.DANGER_TEXT : Colors.BONE);
        if (visibleRow) {
            boolean wholeRow = r.kind == Kind.ACCENT || r.kind == Kind.EDITOR || r.kind == Kind.DONATE;
            if (wholeRow) {
                ui.click(r.id, x, y, right - x, ROW_H, r.onClick, resettable ? r.onReset : null);
            } else if (resettable) {
                // the label part of the row: a right click resets
                ui.click(r.id + "#label", x, y, Math.max(0f, right - controlW - 6f - x), ROW_H, null, r.onReset);
            }
        }
        control(ui, g, r, x, y, right, cy, held, visibleRow, false);
    }

    /**
     * Draws the control of a row at the right edge (or only measures it); returns its width. Hit areas go on top of the
     * label area registered by {@link #row}.
     */
    private float control(Ui ui, Gfx g, Row r, float x, float y, float right, float cy, BoolSetting held, boolean hits, boolean measure) {
        switch (r.kind) {
            case SETTING -> {
                Setting<?> s = r.setting;
                if (s instanceof BoolSetting b) {
                    return toggle(ui, g, r, right, cy, held != null ? false : b.on(), held != null, hits, measure);
                }
                if (s instanceof FloatSetting f) {
                    return slider(ui, g, r, right, cy, f, hits, measure);
                }
                if (s instanceof ColorSetting c) {
                    return swatches(ui, g, r, right, cy, c.swatches(), c.get(), hits, measure);
                }
                if (s instanceof ChoiceSetting c) {
                    return choice(ui, g, r, right, cy, c, hits, measure);
                }
                if (s instanceof TextSetting t && Features.hitSounds != null) {
                    return fileChoice(ui, g, r, right, cy, t, hits, measure);
                }
                return 0f;
            }
            case SCALE -> {
                return slider(ui, g, r, right, cy, (FloatSetting) r.setting, hits, measure);
            }
            case KEY, ACTION_KEY -> {
                return keyChip(ui, g, r, right, cy, hits, measure);
            }
            case EDITOR -> {
                Editable e = (Editable) r.module;
                boolean ready = e.editorReady();
                int code = ready ? 1 : 0;
                if (r.code != code) {
                    r.code = code;
                    r.value = Txt.tr(ready ? "phase-core.clickgui.open_editor" : "phase-core.clickgui.in_world_only");
                }
                String label = r.value;
                float bw = Txt.width(g, label, Txt.SMALL, Weight.MEDIUM) + 14f;
                if (!measure) {
                    float hv = ready ? ui.hover(r.id) : 0f;
                    g.pushAlpha(ready ? 1f : 0.5f);
                    Controls.secondary(g, right - bw, cy - 8f, bw, 16f, 5f, hv);
                    Txt.draw(g, label, right - bw + 7f, cy - Txt.height(g, Txt.SMALL) / 2f, Txt.SMALL, Colors.BONE, Weight.MEDIUM);
                    g.popAlpha();
                }
                return bw;
            }
            case DONATE -> {
                if (r.code != 0) {
                    r.code = 0;
                    r.value = Txt.tr("phase-core.support.donate");
                }
                float bw = Txt.width(g, r.value, Txt.SMALL, Weight.SEMIBOLD) + 18f;
                if (!measure) {
                    int text = Controls.primary(g, right - bw, cy - 9f, bw, 18f, 5f, ui.hover(r.id));
                    Txt.draw(g, r.value, right - bw + 9f, cy - Txt.height(g, Txt.SMALL) / 2f, Txt.SMALL, text, Weight.SEMIBOLD);
                }
                return bw;
            }
            case ACCENT -> {
                if (!measure && ThemeAccent.values()[r.index] == ThemeAccent.active()) {
                    Icons.draw(g, Icon.CHECK, right - 6f, cy, 10f, ThemeAccent.current());
                }
                return 12f;
            }
            case HUD_LOOK -> {
                return segments(ui, g, r, right, cy, labels(r, "phase-core.hud.look.plate", "phase-core.hud.look.glass",
                        "phase-core.hud.look.line"), HudLook.active().ordinal(), hits, measure);
            }
            case HUD_PLATE -> {
                int state = plateState();
                return segments(ui, g, r, right, cy, labels(r, "phase-core.pult.hud.plate_on", "phase-core.pult.hud.plate_off"),
                        state, hits, measure);
            }
            case HUD_OPACITY -> {
                List<HudStyle> styles = styles();
                return styles.isEmpty() ? 0f : slider(ui, g, r, right, cy, styles.get(0).opacity, hits, measure);
            }
            case HUD_COLOR -> {
                List<HudStyle> styles = styles();
                if (styles.isEmpty()) {
                    return 0f;
                }
                ColorSetting first = styles.get(0).accent;
                int value = first.get();
                for (HudStyle s : styles) {
                    if (s.accent.get() != value) {
                        value = Integer.MIN_VALUE;
                        break;
                    }
                }
                return swatches(ui, g, r, right, cy, first.swatches(), value, hits, measure);
            }
            case UI_SCALE -> {
                return segments(ui, g, r, right, cy, scaleLabels(r), scaleIndex(config().uiScale), hits, measure);
            }
            case MOTION -> {
                return toggle(ui, g, r, right, cy, config().reducedMotion, false, hits, measure);
            }
            case SOUND_FOLDER -> {
                float b = 16f;
                if (!measure && hits) {
                    W.icon(ui, g, r.id + "#open", right - b, cy - b / 2f, b, Icon.FOLDER, false, this::openSounds);
                    W.icon(ui, g, r.id + "#refresh", right - b * 2f - 4f, cy - b / 2f, b, Icon.REFRESH, false, this::refreshSounds);
                }
                return b * 2f + 4f;
            }
            case LANGUAGE -> {
                String[] langs = r.options != null ? r.options : (r.options = new String[]{"Русский", "English"});
                int on = LauncherSync.RU.equals(LanguageSync.currentSyncLanguage(Minecraft.getInstance())) ? 0 : 1;
                return segments(ui, g, r, right, cy, langs, on, hits, measure);
            }
            default -> {
                return 0f;
            }
        }
    }

    private String[] labels(Row r, String... keys) {
        if (r.options == null) {
            String[] options = new String[keys.length];
            for (int i = 0; i < keys.length; i++) {
                options[i] = Txt.tr(keys[i]);
            }
            r.options = options;
        }
        return r.options;
    }

    private String[] scaleLabels(Row r) {
        if (r.options == null) {
            r.options = new String[]{Txt.tr("phase-core.settings.ui_scale.auto"), "85%", "100%", "125%"};
        }
        return r.options;
    }

    static int scaleIndex(float value) {
        if (value <= 0f) {
            return 0;
        }
        int best = 2;
        float bestDistance = Float.MAX_VALUE;
        for (int i = 1; i < UI_SCALES.length; i++) {
            float d = Math.abs(UI_SCALES[i] - value);
            if (d < bestDistance) {
                bestDistance = d;
                best = i;
            }
        }
        return best;
    }

    /** 0 when every widget has a plate, 1 when none has, -1 when they differ. */
    static int plateState() {
        int on = 0;
        int total = 0;
        for (HudStyle s : styles()) {
            total++;
            if (s.background.on()) {
                on++;
            }
        }
        return on == total ? 0 : on == 0 ? 1 : -1;
    }

    private float toggle(Ui ui, Gfx g, Row r, float right, float cy, boolean on, boolean held, boolean hits, boolean measure) {
        float w = 22f;
        float h = 12f;
        if (measure) {
            return w;
        }
        String sid = r.id + "#sw";
        Anim a = ui.anim(sid, () -> Anim.move(on ? 1f : 0f, Controls.SWITCH_MS));
        a.set(on);
        g.pushAlpha(held ? 0.45f : 1f);
        Controls.phaseSwitch(g, right - w, cy - h / 2f, w, h, a.get(), ui.hover(sid));
        g.popAlpha();
        if (hits) {
            ui.click(sid, right - w - 4f, cy - h / 2f - 4f, w + 8f, h + 8f, r.onClick, r.onReset);
        }
        return w;
    }

    private float slider(Ui ui, Gfx g, Row r, float right, float cy, FloatSetting f, boolean hits, boolean measure) {
        float vw = 26f;
        // a narrow inspector gives the label the room and keeps the track usable
        float sw = Math.max(50f, Math.min(SLIDER_W, width * 0.3f));
        float total = sw + 8f + vw;
        if (measure) {
            return total;
        }
        float fraction = f.fraction();
        if (f.value() != r.shown) {
            r.shown = f.value();
            r.value = f.display();
        }
        float sx = right - total;
        r.sliderX = sx;
        r.sliderW = sw;
        String sid = r.id + "#slider";
        Controls.slider(g, sx, cy, sw, fraction, ui.hover(sid));
        float tw = Txt.monoWidth(g, r.value, VALUE);
        Txt.mono(g, r.value, right - tw, cy - Txt.height(g, VALUE, Family.MONO) / 2f, VALUE, Colors.DUST);
        if (hits) {
            ui.drag(sid, sx - 4f, cy - 7f, sw + 8f, 14f, r.drag);
            ui.click(sid + "#rc", sx - 4f, cy - 7f, total + 4f, 14f, null, r.onReset);
        }
        return total;
    }

    private float swatches(Ui ui, Gfx g, Row r, float right, float cy, int[] colors, int value, boolean hits, boolean measure) {
        float step = 10.5f;
        float total = step * colors.length;
        if (measure) {
            return total;
        }
        float x0 = right - total;
        int accent = ThemeAccent.current();
        for (int i = 0; i < colors.length; i++) {
            float cx = x0 + step * i + step / 2f;
            String sid = r.id + "#c" + i;
            float hv = ui.hover(sid);
            boolean theme = colors[i] == ColorSetting.THEME;
            if (colors[i] == value) {
                g.ring(cx, cy, 5.2f, g.px() * 1.5f, Colors.BONE);
            }
            float rr = 3.4f + 0.4f * hv;
            if (theme) {
                g.moonPhase(cx, cy, rr, 0.62f, false, accent, Colors.withAlpha(accent, 0.28f));
            } else {
                g.circle(cx, cy, rr, colors[i]);
            }
            if (hits) {
                final int c = colors[i];
                ui.click(sid, cx - step / 2f, cy - 6f, step, 12f, () -> pickColor(r, c), r.onReset);
            }
        }
        return total;
    }

    private float choice(Ui ui, Gfx g, Row r, float right, float cy, ChoiceSetting c, boolean hits, boolean measure) {
        if (r.options == null) {
            r.options = new String[c.options().size()];
            for (int i = 0; i < r.options.length; i++) {
                r.options[i] = Txt.tr(ChoiceSetting.labelKey(c.options().get(i)));
            }
        }
        int selected = c.options().indexOf(c.get());
        return segments(ui, g, r, right, cy, r.options, selected, hits, measure);
    }

    /** Segments while they fit in about half of the row, otherwise the value between two arrows. */
    private float segments(Ui ui, Gfx g, Row r, float right, float cy, String[] labels, int selected, boolean hits, boolean measure) {
        if (r.optionW == null || r.optionW.length != labels.length) {
            r.optionW = new float[labels.length];
            for (int i = 0; i < labels.length; i++) {
                r.optionW[i] = Txt.width(g, labels[i], Txt.SMALL, Weight.MEDIUM) + 12f;
            }
        }
        float total = 2.4f;
        for (float ow : r.optionW) {
            total += ow;
        }
        float room = width * 0.62f;
        float h = 17f;
        if (total <= room) {
            if (measure) {
                return total;
            }
            float x = right - total;
            Controls.segmentTrack(g, x, cy - h / 2f, total, h);
            float ox = x + 1.2f;
            for (int i = 0; i < labels.length; i++) {
                String sid = r.id + "#o" + i;
                float hv = ui.hover(sid);
                if (i == selected) {
                    Controls.segmentThumb(g, ox, cy - h / 2f + 1.2f, r.optionW[i], h - 2.4f);
                }
                int color = i == selected ? Colors.BONE : Colors.lerp(Colors.DUST, Colors.BONE, hv);
                Txt.draw(g, labels[i], ox + 6f, cy - Txt.height(g, Txt.SMALL) / 2f, Txt.SMALL, color, Weight.MEDIUM);
                if (hits) {
                    final int index = i;
                    ui.click(sid, ox, cy - h / 2f, r.optionW[i], h, () -> pick(r, index), r.onReset);
                }
                ox += r.optionW[i];
            }
            return total;
        }
        float widest = 0f;
        for (float ow : r.optionW) {
            widest = Math.max(widest, ow);
        }
        float arrow = 12f;
        float all = widest + arrow * 2f;
        if (measure) {
            return all;
        }
        float x = right - all;
        String prev = r.id + "#prev";
        String next = r.id + "#next";
        Icons.draw(g, Icon.CHEVRON_LEFT, x + arrow / 2f, cy, 9f, Colors.lerp(Colors.DUST, Colors.BONE, ui.hover(prev)));
        Icons.draw(g, Icon.CHEVRON_RIGHT, x + all - arrow / 2f, cy, 9f, Colors.lerp(Colors.DUST, Colors.BONE, ui.hover(next)));
        String label = selected >= 0 ? labels[selected] : "—";
        float lw = Txt.width(g, label, Txt.SMALL, Weight.MEDIUM);
        Txt.draw(g, label, x + (all - lw) / 2f, cy - Txt.height(g, Txt.SMALL) / 2f, Txt.SMALL, Colors.BONE, Weight.MEDIUM);
        if (hits) {
            int n = labels.length;
            int at = Math.max(0, selected);
            ui.click(prev, x, cy - 7f, arrow, 14f, () -> pick(r, Math.floorMod(at - 1, n)), r.onReset);
            ui.click(next, x + all - arrow, cy - 7f, arrow, 14f, () -> pick(r, Math.floorMod(at + 1, n)), r.onReset);
        }
        return all;
    }

    private float keyChip(Ui ui, Gfx g, Row r, float right, float cy, boolean hits, boolean measure) {
        boolean cap = capturing == r;
        int code;
        String bound = null;
        if (cap) {
            code = Integer.MAX_VALUE;
        } else if (r.kind == Kind.ACTION_KEY) {
            KeyMapping b = ((ActionKeyModule) r.module).key();
            bound = b.saveString();
            code = bound.hashCode();
        } else {
            code = ((KeySetting) r.setting).key();
        }
        if (code != r.code || r.valueOf == null) {
            r.code = code;
            if (cap) {
                r.value = Txt.tr("phase-core.clickgui.press_key");
                r.valueOf = Boolean.FALSE;
            } else if (r.kind == Kind.ACTION_KEY) {
                KeyMapping b = ((ActionKeyModule) r.module).key();
                boolean none = b.isUnbound();
                r.value = none ? Txt.tr("phase-core.clickgui.no_key") : KeyLabels.of(b);
                r.valueOf = !none;
            } else {
                KeySetting k = (KeySetting) r.setting;
                r.value = k.bound() ? KeyLabels.fromKeyCode(k.key()) : Txt.tr("phase-core.clickgui.no_key");
                r.valueOf = k.bound();
            }
        }
        String key = r.value;
        boolean mono = Boolean.TRUE.equals(r.valueOf);
        float tw = mono ? Txt.monoWidth(g, key, VALUE) : Txt.width(g, key, Txt.SMALL);
        float kw = Math.max(40f, tw + 12f);
        if (measure) {
            return kw;
        }
        String kid = r.resetId + "#key";
        float hv = ui.hover(kid);
        int accent = ThemeAccent.current();
        float kh = 15f;
        g.round(right - kw, cy - kh / 2f, kw, kh, 3.5f, cap ? Colors.withAlpha(accent, 0.22f) : Colors.withAlpha(Colors.BONE, 0.06f + 0.05f * hv));
        g.stroke(right - kw, cy - kh / 2f, kw, kh, 3.5f, g.px(), cap ? accent : Colors.withAlpha(Colors.BONE, 0.14f));
        if (mono) {
            Txt.mono(g, key, right - kw + (kw - tw) / 2f, cy - Txt.height(g, VALUE, Family.MONO) / 2f, VALUE, Colors.BONE);
        } else {
            Txt.draw(g, key, right - kw + (kw - tw) / 2f, cy - Txt.height(g, Txt.SMALL) / 2f, Txt.SMALL, cap ? Colors.BONE : Colors.DUST);
        }
        if (hits) {
            ui.click(kid, right - kw, cy - kh / 2f, kw, kh, r.onClick, r.onReset);
        }
        return kw;
    }

    /** The player's own sound files of a folder, chosen with two arrows; a quiet note while the folder is empty. */
    private float fileChoice(Ui ui, Gfx g, Row r, float right, float cy, TextSetting t, boolean hits, boolean measure) {
        List<String> files = Features.hitSounds.files(t == Features.hitSounds.fileSetting(true));
        if (r.valueOf != files) {
            r.valueOf = files;
            r.optionW = null;
            if (files.isEmpty()) {
                r.options = new String[]{Txt.tr("phase-core.sounds.none")};
            } else {
                r.options = new String[files.size()];
                for (int i = 0; i < files.size(); i++) {
                    r.options[i] = Txt.fit(g, files.get(i), Txt.SMALL, 96f, Weight.MEDIUM);
                }
            }
        }
        if (files.isEmpty()) {
            float tw = Txt.width(g, r.options[0], Txt.SMALL);
            if (!measure) {
                Txt.draw(g, r.options[0], right - tw, cy - Txt.height(g, Txt.SMALL) / 2f, Txt.SMALL, Colors.ASH);
            }
            return tw;
        }
        return segments(ui, g, r, right, cy, r.options, files.indexOf(t.get()), hits, measure);
    }

    private void refreshSounds() {
        Features.hitSounds.refresh();
        int n = Features.hitSounds.files(false).size() + Features.hitSounds.files(true).size();
        host.toast(Txt.tr("phase-core.sounds.found", n));
    }

    private void openSounds() {
        Features.hitSounds.folders();
        java.nio.file.Path dir = Features.hitSounds.folder(false);
        if (dir != null) {
            GameCompat.openFolder(dir.getParent());
        }
    }

    /** The nick field and the button that adds the friend. */
    private void friendField(Ui ui, Gfx g, Row r, float x, float cy, float w, boolean hits) {
        if (r.epoch != Txt.epoch()) {
            r.epoch = Txt.epoch();
            r.label = Txt.tr("phase-core.friends.nick");
            r.value = Txt.tr("phase-core.friends.add");
        }
        float h = 17f;
        float bw = Txt.width(g, r.value, Txt.SMALL, Weight.MEDIUM) + 20f;
        float fw = w - bw - 6f;
        float fy = cy - h / 2f;
        String fid = r.id + "#field";
        float hv = ui.hover(fid);
        int accent = ThemeAccent.current();
        g.round(x, fy, fw, h, 5f, Colors.withAlpha(Colors.BONE, 0.05f + 0.02f * hv));
        g.stroke(x, fy, fw, h, 5f, g.px(), typing ? Colors.withAlpha(accent, 0.6f) : Colors.withAlpha(Colors.BONE, 0.10f + 0.06f * hv));
        Icons.draw(g, Icon.PERSON_ADD, x + 9f, cy, 9f, typing ? Colors.DUST : Colors.ASH);
        float tx = x + 18f;
        float ty = cy - Txt.height(g, Txt.SMALL) / 2f;
        if (nick.isEmpty() && !typing) {
            Txt.draw(g, r.label, tx, ty, Txt.SMALL, Colors.ASH);
        } else {
            Txt.mono(g, nick, tx, cy - Txt.height(g, VALUE, Family.MONO) / 2f, VALUE, Colors.BONE);
            if (typing && (Motion.reduced() || Motion.millis() % 1000 < 560)) {
                float caret = tx + Txt.monoWidth(g, nick, VALUE) + 1f;
                g.rect(caret, ty - 1f, g.px() * 1.5f, Txt.height(g, Txt.SMALL) + 2f, Colors.BONE);
            }
        }
        String bid = r.id + "#add";
        boolean ready = FriendList.validName(nick);
        float bh = ready ? ui.hover(bid) : 0f;
        g.pushAlpha(ready ? 1f : 0.5f);
        Controls.secondary(g, x + w - bw, fy, bw, h, 5f, bh);
        Icons.draw(g, Icon.PLUS, x + w - bw + 9f, cy, 8f, Colors.BONE);
        Txt.draw(g, r.value, x + w - bw + 15f, ty, Txt.SMALL, Colors.BONE, Weight.MEDIUM);
        g.popAlpha();
        if (hits) {
            ui.click(fid, x, fy, fw, h, () -> typing = true);
            ui.click(bid, x + w - bw, fy, bw, h, this::addFriend);
        }
    }

    /** One friend: a dot of the friend colour, the name, «in this world» when they are here, and a remove button. */
    private void friend(Ui ui, Gfx g, Row r, float x, float cy, float w, boolean hits) {
        Minecraft mc = Minecraft.getInstance();
        boolean here = mc.getConnection() != null && mc.getConnection().getPlayerInfo(r.label) != null;
        g.circle(x + 4f, cy, 2.6f, Features.friends.color());
        Txt.mono(g, r.label, x + 12f, cy - Txt.height(g, VALUE, Family.MONO) / 2f, VALUE, Colors.BONE);
        float right = x + w - 18f;
        if (here) {
            if (r.code != Txt.epoch()) {
                r.code = Txt.epoch();
                r.valueOf = Txt.tr("phase-core.friends.here");
            }
            String status = (String) r.valueOf;
            float sw = Txt.width(g, status, Txt.SMALL);
            g.circle(right - sw - 9f, cy, 2f, Colors.OK);
            Txt.draw(g, status, right - sw - 4f, cy - Txt.height(g, Txt.SMALL) / 2f, Txt.SMALL, Colors.DUST);
        }
        if (hits) {
            W.close(ui, g, r.id + "#remove", x + w - 15f, cy - 7.5f, 15f, Icon.CLOSE, () -> removeFriend(r));
        } else {
            Icons.draw(g, Icon.CLOSE, x + w - 7.5f, cy, 8.7f, Colors.DUST);
        }
    }

    /** Text typed while the nick field has the keyboard; returns true when used. */
    boolean type(char chr) {
        if (!typing) {
            return false;
        }
        boolean letter = chr >= 'a' && chr <= 'z' || chr >= 'A' && chr <= 'Z' || chr >= '0' && chr <= '9' || chr == '_';
        if (letter && nick.length() < FriendList.MAX_NAME) {
            nick = nick + chr;
        }
        return true;
    }

    private void addFriend() {
        String name = nick.trim();
        if (!FriendList.validName(name)) {
            host.toast(Txt.tr("phase-core.friends.bad_name"));
            typing = true;
            return;
        }
        FriendList list = Features.friends.list();
        if (list.contains(name)) {
            host.toast(Txt.tr("phase-core.friends.already", name));
            nick = "";
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        PlayerInfo online = mc.getConnection() == null ? null : mc.getConnection().getPlayerInfo(name);
        UUID uuid = online == null ? null : GameCompat.uuid(online.getProfile());
        String shown = online == null ? name : GameCompat.name(online.getProfile());
        if (list.add(shown, uuid)) {
            host.undo().push(Txt.tr("phase-core.friends.undo_add", shown), () -> list.remove(shown));
            host.toast(Txt.tr("phase-core.friends.added", shown));
            nick = "";
            typing = false;
        } else {
            host.toast(Txt.tr("phase-core.friends.full"));
        }
    }

    private void removeFriend(Row r) {
        String name = r.label;
        String uuid = r.value;
        FriendList list = Features.friends.list();
        if (list.remove(name)) {
            host.undo().push(Txt.tr("phase-core.friends.undo_remove", name),
                    () -> list.add(name, uuid.isEmpty() ? null : UUID.fromString(uuid)));
            host.toast(Txt.tr("phase-core.friends.removed", name));
        }
    }

    /** Width of the inspector in the current frame. */
    private float width;

    // ---- stage -----------------------------------------------------------------------------------

    private void stage(Ui ui, Gfx g, float x, float y, float w, float h) {
        width = w;
        g.round(x, y, w, h, 9f, Colors.withAlpha(0xFF121214, 0.92f));
        g.glow(x + w * 0.6f, y + h * 0.55f, w * 0.5f, h * 0.55f, Colors.withAlpha(Colors.BONE, 0.07f));
        g.stroke(x, y, w, h, 9f, g.px(), Colors.withAlpha(Colors.BONE, 0.06f));
        ModuleCategory cat = module != null ? module.category() : ModuleCategory.SYSTEM;
        boolean live = false;
        if (module != null) {
            switch (cat) {
                case COMBAT, CHARACTER -> {
                    player(ui, g, x, y, w, h);
                    live = true;
                }
                case INTERFACE -> live = widget(g, x, y, w, h);
                default -> look(g, x, y, w, h);
            }
        } else {
            page(g, x, y, w, h);
        }
        state(g, x + 9f, y + 9f, live);
    }

    private void state(Gfx g, float x, float y, boolean live) {
        int key;
        int dot;
        if (module == null) {
            key = 0;
            dot = ThemeAccent.current();
        } else if (module.blocked() != null) {
            key = 1;
            dot = Colors.DANGER;
        } else if (module.isEnabled()) {
            key = live ? 2 : 3;
            dot = Colors.OK;
        } else {
            key = 4;
            dot = Colors.ASH;
        }
        if (key != stateKey || stateEpoch != Txt.epoch()) {
            stateKey = key;
            stateEpoch = Txt.epoch();
            stateLabel = Txt.tr(switch (key) {
                case 0 -> "phase-core.pult.state.system";
                case 1 -> "phase-core.pult.state.limited";
                case 2 -> "phase-core.pult.state.live";
                case 3 -> "phase-core.pult.state.on";
                default -> "phase-core.pult.state.off";
            });
        }
        float s = 0.72f;
        float th = Txt.height(g, s, Family.MONO);
        g.circle(x + 2.5f, y + th / 2f, 2.2f, dot);
        Txt.mono(g, stateLabel, x + 8f, y, s, Colors.DUST);
    }

    /** Combat and Character: the player, turnable with the mouse, with the module's card or frame. */
    private void player(Ui ui, Gfx g, float x, float y, float w, float h) {
        Minecraft mc = Minecraft.getInstance();
        Options o = mc.options;
        preview.parts(o::isModelPartEnabled, o.mainHand().get());
        boolean card = !module.hudElements().isEmpty();
        // with a card in the bottom-left corner the player steps aside to the right
        float cx = x + w * (card ? 0.7f : 0.5f);
        float feet = y + h - 10f;
        float ph = h * 0.78f;
        g.glow(cx, feet, w * 0.26f, 5f, Colors.withAlpha(Colors.BONE, 0.14f));
        LocalSkin skin = LocalSkin.get();
        preview.render(g, cx, feet, ph, ui.mx, ui.my, skin.skinTexture(), skin.slim(), skin.capeTexture());
        ui.drag("insp#doll", x, y + 18f, w, h - 18f, previewDrag);
        if (module == Features.hitboxes) {
            float hw = ph * 0.2f;
            int c = Features.hitboxes.color();
            if (Features.hitboxes.fill.on()) {
                g.rect(cx - hw, feet - ph * 1.03f, hw * 2f, ph * 1.03f, Colors.withAlpha(c, Features.hitboxes.fillOpacity()));
            }
            g.stroke(cx - hw, feet - ph * 1.03f, hw * 2f, ph * 1.03f, 0f, g.px() * Features.hitboxes.width() * 0.5f, c);
            if (Features.hitboxes.eyes.on()) {
                g.hline(cx - hw, feet - ph * 0.9f, hw * 2f, Colors.DANGER);
            }
            if (Features.hitboxes.look.on()) {
                g.line(cx, feet - ph * 0.9f, cx + hw * 2.4f, feet - ph * 0.93f, g.px() * 1.5f, Colors.ICE);
            }
        }
        combat.draw(g, module, cx, feet, ph);
        character.draw(g, module, cx, feet, ph);
        if (card) {
            HudElement e = module.hudElements().get(0);
            hud(g, mc, e, x + 8f, y + h - 8f, w * 0.7f - ph * 0.22f - 14f, h * 0.34f, false);
        }
    }

    /** Interface: the widget itself, at its size on screen when it fits. */
    private boolean widget(Gfx g, float x, float y, float w, float h) {
        Minecraft mc = Minecraft.getInstance();
        if (!module.hudElements().isEmpty()) {
            HudElement e = module.hudElements().get(0);
            if (hud(g, mc, e, x + w / 2f, y + h / 2f + 6f, w - 24f, h - 44f, true)) {
                return true;
            }
        }
        if (module == Features.crosshair) {
            float k = 3f;
            float cx = x + w / 2f;
            float cy = y + h / 2f + 6f;
            float before = g.pxPerUnit();
            g.flush();
            GuiPose.push(g.ctx());
            GuiPose.translate(g.ctx(), g.snap(cx), g.snap(cy));
            GuiPose.scale(g.ctx(), k, k);
            g.setPxPerUnit(before * k);
            Features.crosshair.draw(g, 0f, 0f, 0f, 1f);
            g.flush();
            GuiPose.pop(g.ctx());
            g.setPxPerUnit(before);
            return true;
        }
        look(g, x, y, w, h);
        return false;
    }

    /**
     * Draws a HUD widget scaled into a box; returns false when it has nothing to show.
     *
     * @param center true: (ax, ay) is the centre; false: (ax, ay) is the bottom-left corner
     */
    private boolean hud(Gfx g, Minecraft mc, HudElement e, float ax, float ay, float maxW, float maxH, boolean center) {
        float ppu = g.pxPerUnit();
        float real = (float) mc.getWindow().getGuiScale() * e.scaleValue() / ppu;
        Txt.beginHud(ppu * real);
        e.update(mc, true);
        Txt.endHud();
        float ew = e.width();
        float eh = e.height();
        if (ew <= 0.5f || eh <= 0.5f) {
            return false;
        }
        float k = Math.min(real, Math.min(maxW / ew, maxH / eh));
        if (Math.abs(k - real) > 0.01f) {
            Txt.beginHud(ppu * k);
            e.update(mc, true);
            Txt.endHud();
            ew = e.width();
            eh = e.height();
            k = Math.min(k, Math.min(maxW / ew, maxH / eh));
        }
        float px = center ? ax - ew * k / 2f : ax;
        float py = center ? ay - eh * k / 2f : ay - eh * k;
        g.flush();
        GuiPose.push(g.ctx());
        GuiPose.translate(g.ctx(), g.snap(px), g.snap(py));
        GuiPose.scale(g.ctx(), k, k);
        g.setPxPerUnit(ppu * k);
        Txt.beginHud(ppu * k);
        g.pushAlpha(module != null && !module.isActive() ? 0.6f : 1f);
        e.render(g, mc, true);
        g.popAlpha();
        Txt.endHud();
        g.flush();
        GuiPose.pop(g.ctx());
        g.setPxPerUnit(ppu);
        return true;
    }

    /** World and Utilities: how to see the change for real. */
    private void look(Gfx g, float x, float y, float w, float h) {
        boolean world = host.inWorld();
        int key = (world ? 1 : 0) + (module != null ? module.category().ordinal() * 2 : 0);
        if (key != hintKey || Math.abs(hintW - w) > 0.01f || hintEpoch != Txt.epoch()) {
            hintKey = key;
            hintEpoch = Txt.epoch();
            hintW = w;
            List<String> lines = Txt.wrap(g, Txt.tr(world ? "phase-core.pult.look.world" : "phase-core.pult.look.menu"), Txt.SMALL,
                    w - 40f, 3);
            hint = lines.toArray(new String[0]);
        }
        float cx = x + w / 2f;
        float total = 22f + hint.length * 11f;
        float ty = y + (h - total) / 2f + 6f;
        if (world) {
            float kw = Txt.monoWidth(g, "Alt", VALUE) + 12f;
            g.round(cx - kw / 2f, ty - 4f, kw, 15f, 3.5f, Colors.withAlpha(Colors.BONE, 0.07f));
            g.stroke(cx - kw / 2f, ty - 4f, kw, 15f, 3.5f, g.px(), Colors.withAlpha(Colors.BONE, 0.14f));
            Txt.mono(g, "Alt", cx - kw / 2f + 6f, ty - 4f + (15f - Txt.height(g, VALUE, Family.MONO)) / 2f, VALUE, Colors.BONE);
        } else {
            Icons.draw(g, module != null ? SpaceSwitch.icon(module.category()) : Icon.MOON, cx, ty + 3f, 14f, Colors.ASH);
        }
        float ly = ty + 22f;
        for (String line : hint) {
            Txt.drawCenter(g, line, cx, ly, Txt.SMALL, Colors.DUST);
            ly += 11f;
        }
    }

    private void page(Gfx g, float x, float y, float w, float h) {
        float cx = x + w / 2f;
        float cy = y + h / 2f + 4f;
        int accent = ThemeAccent.current();
        switch (page) {
            case ACCENT -> {
                float r = Math.min(w, h) * 0.22f;
                g.glow(cx, cy, r * 2.2f, r * 2.2f, Colors.withAlpha(accent, 0.16f));
                g.moonPhase(cx, cy, r, 0.62f, false, accent, Colors.withAlpha(accent, 0.16f));
            }
            case HUD_STYLE -> {
                Minecraft mc = Minecraft.getInstance();
                Module fps = modules().find(ModuleIds.FPS).orElse(null);
                Module ping = modules().find(ModuleIds.PING).orElse(null);
                if (fps != null && !fps.hudElements().isEmpty()) {
                    hud(g, mc, fps.hudElements().get(0), cx, cy - 12f, w - 30f, h * 0.28f, true);
                }
                if (ping != null && !ping.hudElements().isEmpty()) {
                    hud(g, mc, ping.hudElements().get(0), cx, cy + 16f, w - 30f, h * 0.28f, true);
                }
            }
            case SCALE -> {
                String v = scaleText();
                float tw = Txt.width(g, Family.DISPLAY, v, Txt.DISPLAY, Weight.SEMIBOLD);
                Txt.draw(g, Family.DISPLAY, v, cx - tw / 2f, cy - Txt.height(g, Txt.DISPLAY, Family.DISPLAY) / 2f, Txt.DISPLAY,
                        Colors.BONE, Weight.SEMIBOLD, false);
            }
            case LANGUAGE -> {
                String v = LauncherSync.RU.equals(LanguageSync.currentSyncLanguage(Minecraft.getInstance())) ? "Русский" : "English";
                float tw = Txt.width(g, Family.DISPLAY, v, 1.6f, Weight.SEMIBOLD);
                Txt.draw(g, Family.DISPLAY, v, cx - tw / 2f, cy - Txt.height(g, 1.6f, Family.DISPLAY) / 2f, 1.6f, Colors.BONE,
                        Weight.SEMIBOLD, false);
            }
            case SERVER -> {
                Icons.draw(g, Icon.LOCK, cx, cy - 4f, 22f, SpaceSwitch.restricted(all()) > 0 ? Colors.DANGER_TEXT : Colors.ASH);
            }
            case SUPPORT -> Icons.draw(g, Icon.HEART, cx, cy, 30f, ThemeAccent.current());
        }
    }

    private String scaleCache = "";
    private float scaleFor = Float.NaN;
    private int scaleEpoch = -1;

    /** "Auto" or the chosen percent, for the scale page and the footer. */
    String scaleText() {
        float v = config().uiScale;
        if (v != scaleFor || scaleEpoch != Txt.epoch()) {
            scaleFor = v;
            scaleEpoch = Txt.epoch();
            scaleCache = v <= 0f ? Txt.tr("phase-core.settings.ui_scale.auto") : Math.round(v * 100f) + "%";
        }
        return scaleCache;
    }

    // ---- actions ---------------------------------------------------------------------------------

    private String undoLabel(Row r) {
        String what = module != null ? Txt.tr(module.nameKey()) : page != null ? Txt.tr(page.nameKey()) : "";
        return Txt.tr("phase-core.pult.undo.setting", what, r.label);
    }

    /** The game's own «open this link?» question first, then the browser. */
    private void donate() {
        var back = host.self();
        String url = Support.page(LauncherSync.RU.equals(LanguageSync.currentSyncLanguage(Minecraft.getInstance())));
        //? if >=26.1 {
        /*ConfirmLinkScreen.confirmLinkNow(back, java.net.URI.create(url));
        *///?} else if >=1.21 {
        ConfirmLinkScreen.confirmLinkNow(back, url);
        //?} else {
        /*ConfirmLinkScreen.confirmLinkNow(url, back, true);
        *///?}
    }

    private void activate(Row r) {
        switch (r.kind) {
            case SETTING -> {
                if (r.setting instanceof BoolSetting b) {
                    if (b.blocked() != null) {
                        host.toast(Txt.tr(b.blocked().translationKey()));
                        return;
                    }
                    host.undo().setting(undoLabel(r), b);
                    b.toggle();
                } else if (r.setting instanceof ChoiceSetting c) {
                    pick(r, Math.floorMod(c.options().indexOf(c.get()) + 1, c.options().size()));
                }
            }
            case KEY, ACTION_KEY -> capturing = capturing == r ? null : r;
            case EDITOR -> {
                Editable e = (Editable) r.module;
                if (e.editorReady()) {
                    host.go(e.editor(host.self()));
                }
            }
            case DONATE -> donate();
            case ACCENT -> {
                ThemeAccent before = ThemeAccent.active();
                ThemeAccent next = ThemeAccent.values()[r.index];
                if (before != next) {
                    host.undo().push(Txt.tr("phase-core.pult.undo.accent"), () -> accent(before));
                    accent(next);
                }
            }
            case MOTION -> {
                boolean before = config().reducedMotion;
                host.undo().push(undoLabel(r), () -> motion(before));
                motion(!before);
            }
            case HUD_PLATE -> pick(r, plateState() == 0 ? 1 : 0);
            case HUD_LOOK -> pick(r, (HudLook.active().ordinal() + 1) % HudLook.values().length);
            case FRIEND_ADD -> {
                if (typing && !nick.isEmpty()) {
                    addFriend();
                } else {
                    typing = true;
                }
            }
            case SOUND_FOLDER -> refreshSounds();
            default -> {
            }
        }
    }

    private static void accent(ThemeAccent theme) {
        core().setAccent(theme);
    }

    private static void motion(boolean on) {
        config().reducedMotion = on;
        Motion.setReduced(on);
        core().config().markDirty();
    }

    private static void look(HudLook look) {
        core().setHudLook(look);
    }

    private static void uiScale(float value) {
        config().uiScale = value;
        core().config().markDirty();
    }

    private void pick(Row r, int index) {
        switch (r.kind) {
            case SETTING -> {
                if (r.setting instanceof ChoiceSetting c && index >= 0 && index < c.options().size() && !c.is(c.options().get(index))) {
                    host.undo().setting(undoLabel(r), c);
                    c.set(c.options().get(index));
                    if (r.module == Features.hitSounds) {
                        Features.hitSounds.preview(c);
                    }
                } else if (r.setting instanceof TextSetting t && Features.hitSounds != null) {
                    List<String> files = Features.hitSounds.files(t == Features.hitSounds.fileSetting(true));
                    if (index >= 0 && index < files.size()) {
                        if (!t.get().equals(files.get(index))) {
                            host.undo().setting(undoLabel(r), t);
                            t.set(files.get(index));
                        }
                        Features.hitSounds.preview(t);
                    }
                }
            }
            case HUD_LOOK -> {
                HudLook before = HudLook.active();
                HudLook next = HudLook.values()[Math.max(0, Math.min(HudLook.values().length - 1, index))];
                if (before != next) {
                    host.undo().push(undoLabel(r), () -> look(before));
                    look(next);
                }
            }
            case HUD_PLATE -> {
                List<Setting<?>> list = new ArrayList<>();
                for (HudStyle s : styles()) {
                    list.add(s.background);
                }
                host.undo().settings(undoLabel(r), list);
                for (HudStyle s : styles()) {
                    s.background.set(index == 0);
                }
            }
            case UI_SCALE -> {
                float before = config().uiScale;
                float next = UI_SCALES[Math.max(0, Math.min(UI_SCALES.length - 1, index))];
                if (before != next) {
                    host.undo().push(undoLabel(r), () -> uiScale(before));
                    uiScale(next);
                }
            }
            case LANGUAGE -> {
                LanguageSync.choose(Minecraft.getInstance(), index == 0 ? LauncherSync.RU : LauncherSync.EN);
            }
            default -> {
            }
        }
    }

    private void pickColor(Row r, int color) {
        if (r.kind == Kind.HUD_COLOR) {
            List<Setting<?>> list = new ArrayList<>();
            for (HudStyle s : styles()) {
                list.add(s.accent);
            }
            host.undo().settings(undoLabel(r), list);
            for (HudStyle s : styles()) {
                s.accent.set(color);
            }
        } else if (r.setting instanceof ColorSetting c && c.get() != color) {
            host.undo().setting(undoLabel(r), c);
            c.set(color);
        }
    }

    private void slide(Row r, float fraction) {
        if (r.kind == Kind.HUD_OPACITY) {
            List<HudStyle> styles = styles();
            if (dragging != r) {
                dragging = r;
                List<Setting<?>> list = new ArrayList<>();
                for (HudStyle s : styles) {
                    list.add(s.opacity);
                }
                host.undo().settings(undoLabel(r), list);
            }
            for (HudStyle s : styles) {
                s.opacity.setFraction(fraction);
            }
            return;
        }
        if (r.setting instanceof FloatSetting f) {
            if (dragging != r) {
                dragging = r;
                host.undo().setting(undoLabel(r), f);
            }
            f.setFraction(fraction);
        }
    }

    private boolean atDefault(Row r) {
        return switch (r.kind) {
            case SETTING, SCALE, KEY -> isDefault(r.setting);
            case ACTION_KEY -> {
                KeyMapping b = ((ActionKeyModule) r.module).key();
                yield b.isDefault();
            }
            case HUD_PLATE -> {
                boolean all = true;
                for (HudStyle s : styles()) {
                    all &= isDefault(s.background);
                }
                yield all;
            }
            case HUD_OPACITY -> {
                boolean all = true;
                for (HudStyle s : styles()) {
                    all &= isDefault(s.opacity);
                }
                yield all;
            }
            case HUD_COLOR -> {
                boolean all = true;
                for (HudStyle s : styles()) {
                    all &= isDefault(s.accent);
                }
                yield all;
            }
            case HUD_LOOK -> HudLook.active() == HudLook.DEFAULT;
            case UI_SCALE -> config().uiScale <= 0f;
            case MOTION -> !config().reducedMotion;
            case FRIEND -> false;
            default -> true;
        };
    }

    private void reset(Row r) {
        if (atDefault(r)) {
            return;
        }
        switch (r.kind) {
            case SETTING, SCALE, KEY -> {
                host.undo().setting(undoLabel(r), r.setting);
                r.setting.reset();
            }
            case ACTION_KEY -> {
                KeyMapping b = ((ActionKeyModule) r.module).key();
                String before = b.saveString();
                host.undo().push(undoLabel(r), () -> bind(b, InputConstants.getKey(before)));
                bind(b, b.getDefaultKey());
            }
            case HUD_PLATE, HUD_OPACITY, HUD_COLOR -> {
                List<Setting<?>> list = new ArrayList<>();
                for (HudStyle s : styles()) {
                    list.add(r.kind == Kind.HUD_PLATE ? s.background : r.kind == Kind.HUD_OPACITY ? s.opacity : s.accent);
                }
                host.undo().settings(undoLabel(r), list);
                for (Setting<?> s : list) {
                    s.reset();
                }
            }
            case HUD_LOOK -> pick(r, HudLook.DEFAULT.ordinal());
            case UI_SCALE -> pick(r, 0);
            case MOTION -> activate(r);
            case FRIEND -> removeFriend(r);
            default -> {
            }
        }
    }

    private static void bind(KeyMapping binding, InputConstants.Key key) {
        binding.setKey(key);
        KeyMapping.resetMapping();
        Minecraft.getInstance().options.save();
    }

    // ---- keyboard --------------------------------------------------------------------------------

    /** A key while a key row waits for one; returns true when used. */
    boolean captureKey(int keyCode, int scanCode) {
        if (typing) {
            switch (keyCode) {
                case GLFW.GLFW_KEY_ESCAPE -> typing = false;
                case GLFW.GLFW_KEY_BACKSPACE -> nick = nick.isEmpty() ? nick : nick.substring(0, nick.length() - 1);
                case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> addFriend();
                default -> {
                }
            }
            return true;
        }
        if (capturing == null) {
            return false;
        }
        Row r = capturing;
        capturing = null;
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            return true;
        }
        boolean clear = keyCode == GLFW.GLFW_KEY_BACKSPACE || keyCode == GLFW.GLFW_KEY_DELETE;
        if (r.kind == Kind.ACTION_KEY) {
            KeyMapping b = ((ActionKeyModule) r.module).key();
            String before = b.saveString();
            host.undo().push(undoLabel(r), () -> bind(b, InputConstants.getKey(before)));
            bind(b, clear ? InputConstants.UNKNOWN : Keys.pressed(keyCode, scanCode));
        } else if (r.setting instanceof KeySetting k) {
            host.undo().setting(undoLabel(r), k);
            k.set(clear ? KeySetting.NONE : keyCode);
        }
        return true;
    }

    /** Tab moved the keyboard here. */
    void enter() {
        focus = visible.isEmpty() ? -1 : Math.max(0, focus);
        while (focus >= 0 && focus < visible.size() && !interactive(visible.get(focus))) {
            focus++;
        }
        if (focus >= visible.size()) {
            focus = -1;
        }
        revealFocus = true;
    }

    boolean hasRows() {
        for (Row r : visible) {
            if (interactive(r)) {
                return true;
            }
        }
        return false;
    }

    /** Arrows, Space, Enter and Delete on the focused row; returns true when used. */
    boolean key(int keyCode) {
        if (visible.isEmpty()) {
            return false;
        }
        switch (keyCode) {
            case GLFW.GLFW_KEY_UP, GLFW.GLFW_KEY_DOWN -> {
                int step = keyCode == GLFW.GLFW_KEY_UP ? -1 : 1;
                int next = focus;
                do {
                    next += step;
                } while (next >= 0 && next < visible.size() && !interactive(visible.get(next)));
                if (next >= 0 && next < visible.size()) {
                    focus = next;
                    revealFocus = true;
                }
                return true;
            }
            case GLFW.GLFW_KEY_LEFT, GLFW.GLFW_KEY_RIGHT -> {
                if (focus >= 0) {
                    adjust(visible.get(focus), keyCode == GLFW.GLFW_KEY_LEFT ? -1 : 1);
                }
                return true;
            }
            case GLFW.GLFW_KEY_SPACE, GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> {
                if (focus >= 0) {
                    activate(visible.get(focus));
                }
                return true;
            }
            case GLFW.GLFW_KEY_DELETE -> {
                if (focus >= 0) {
                    reset(visible.get(focus));
                }
                return true;
            }
            default -> {
                return false;
            }
        }
    }

    private void adjust(Row r, int dir) {
        switch (r.kind) {
            case SETTING, SCALE -> {
                if (r.setting instanceof FloatSetting f) {
                    host.undo().setting(undoLabel(r), f);
                    f.set(f.value() + dir * (f.step() > 0f ? f.step() : (f.max() - f.min()) / 20f));
                } else if (r.setting instanceof ChoiceSetting c) {
                    pick(r, Math.floorMod(c.options().indexOf(c.get()) + dir, c.options().size()));
                } else if (r.setting instanceof BoolSetting b && b.on() != dir > 0) {
                    activate(r);
                } else if (r.setting instanceof ColorSetting c) {
                    int[] colors = c.swatches();
                    int at = 0;
                    for (int i = 0; i < colors.length; i++) {
                        if (colors[i] == c.get()) {
                            at = i;
                        }
                    }
                    pickColor(r, colors[Math.floorMod(at + dir, colors.length)]);
                }
            }
            case UI_SCALE -> pick(r, Math.max(0, Math.min(UI_SCALES.length - 1, scaleIndex(config().uiScale) + dir)));
            case LANGUAGE -> pick(r, dir < 0 ? 0 : 1);
            case HUD_PLATE -> pick(r, dir < 0 ? 0 : 1);
            case HUD_LOOK -> pick(r, HudLook.active().ordinal() + dir);
            case MOTION -> {
                if (config().reducedMotion != dir > 0) {
                    activate(r);
                }
            }
            case HUD_OPACITY -> {
                List<HudStyle> styles = styles();
                if (!styles.isEmpty()) {
                    FloatSetting first = styles.get(0).opacity;
                    float f = first.fraction() + dir * first.step() / (first.max() - first.min());
                    dragging = null;
                    slide(r, f);
                    dragging = null;
                }
            }
            case ACCENT -> {
                int next = Math.floorMod(ThemeAccent.active().ordinal() + dir, ThemeAccent.values().length);
                for (Row other : visible) {
                    if (other.kind == Kind.ACCENT && other.index == next) {
                        activate(other);
                    }
                }
            }
            default -> {
            }
        }
    }
}
