package dev.phasecore.ui.screen;

import dev.phasecore.PhaseCoreClient;
import dev.phasecore.config.ConfigLibrary;
import dev.phasecore.config.ConfigStore;
import dev.phasecore.config.NamedConfig;
import dev.phasecore.config.ShareCode;
import dev.phasecore.module.UndoStack;
import dev.phasecore.ui.Ui;
import dev.phasecore.ui.W;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.core.Motion;
import dev.phasecore.ui.core.ThemeAccent;
import dev.phasecore.ui.render.FontTiers.Weight;
import dev.phasecore.ui.render.Gfx;
import dev.phasecore.ui.render.Icons;
import dev.phasecore.ui.render.Icons.Icon;
import dev.phasecore.ui.render.Txt;
import net.minecraft.client.MinecraftClient;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * «Конфиг ▾» of the Pult header: the built-in configs of Phase and the player's own, the loaded one marked (with
 * «изменён» once the live state differs), and what can be done with them: save as, update, rename, delete (asked
 * first), copy the share code, paste one. A click on a config loads it; Ctrl+Z takes the load back.
 */
final class ConfigsPopover implements PhaseScreen.Popover {
    /** What the popover asks of the Pult. */
    interface Host {
        UndoStack undo();

        void toast(String text);

        /** Right edge of the header chip. */
        float anchorRight();

        /** Bottom edge of the header chip, with the window's slide. */
        float anchorBottom();

        /** The loaded config or its state changed: the header refreshes its chip. */
        void configChanged();
    }

    private enum Mode { LIST, SAVE_AS, RENAME, CONFIRM }

    private enum Kind { HEADING, BUILT_IN, OWN, EMPTY }

    private record Item(Kind kind, NamedConfig config, String label, String count) {
    }

    private static final float WIDTH = 256f;
    private static final float ROW = 22f;
    private static final float HEAD = 17f;
    private static final float ACTION_H = 21f;
    private static final float GAP = 3f;

    private final Host host;
    private final List<Item> items = new ArrayList<>();
    private int itemsEpoch = -1;
    private boolean itemsStale = true;
    private Mode mode = Mode.LIST;
    private String text = "";
    private NamedConfig target;
    private String error;
    private int first;
    private int shown;
    private float listH;
    private boolean overflow;

    ConfigsPopover(Host host) {
        this.host = host;
    }

    private static ConfigLibrary lib() {
        return PhaseCoreClient.get().configs();
    }

    /** Name of a config as the player sees it: built-in names are translated. */
    static String title(NamedConfig c) {
        return c.builtIn && c.nameKey != null ? Txt.tr(c.nameKey) : c.name;
    }

    /** The popover opens: the folder is read again, the list starts at the top. */
    void opened() {
        lib().refresh();
        itemsStale = true;
        mode = Mode.LIST;
        error = null;
        text = "";
        target = null;
        first = 0;
    }

    /** The name field has the keyboard. */
    boolean typing() {
        return mode == Mode.SAVE_AS || mode == Mode.RENAME;
    }

    // ---- items ------------------------------------------------------------------------------------

    private void items() {
        if (!itemsStale && itemsEpoch == Txt.epoch()) {
            return;
        }
        itemsStale = false;
        itemsEpoch = Txt.epoch();
        items.clear();
        // the player's own come first: on a small screen they are what fits without scrolling
        items.add(new Item(Kind.HEADING, null, Txt.tr("phase-core.configs.own"), ""));
        List<NamedConfig> own = lib().user();
        if (own.isEmpty()) {
            items.add(new Item(Kind.EMPTY, null, Txt.tr("phase-core.configs.empty"), ""));
        }
        for (NamedConfig c : own) {
            items.add(new Item(Kind.OWN, c, c.name, Txt.tr("phase-core.configs.modules", c.enabledModules())));
        }
        items.add(new Item(Kind.HEADING, null, Txt.tr("phase-core.configs.built_in"), ""));
        for (NamedConfig c : lib().builtIns()) {
            items.add(new Item(Kind.BUILT_IN, c, title(c), Txt.tr("phase-core.configs.modules", c.enabledModules())));
        }
    }

    private static float heightOf(Item item) {
        return item.kind == Kind.HEADING ? HEAD : ROW;
    }

    private float actionsH() {
        float h = switch (mode) {
            case LIST -> 3 * ACTION_H + 2 * GAP;
            case SAVE_AS, RENAME -> 12f + 23f + 7f + W.BUTTON_H;
            case CONFIRM -> 14f + 7f + W.BUTTON_H;
        };
        return h + (error != null ? 16f : 0f);
    }

    @Override
    public float[] bounds(float screenW, float screenH) {
        items();
        float top = host.anchorBottom() + 4f;
        float fixed = 24f + 7f + 7f + actionsH() + 11f;
        float room = Math.max(ROW * 4f, screenH - top - 8f - fixed);
        float all = 0f;
        for (Item i : items) {
            all += heightOf(i);
        }
        // scrolled by whole items, so nothing is ever cut in half
        int maxFirst = 0;
        float tail = 0f;
        for (int i = items.size() - 1; i >= 0; i--) {
            tail += heightOf(items.get(i));
            if (tail > room) {
                maxFirst = i + 1;
                break;
            }
        }
        first = Math.max(0, Math.min(first, maxFirst));
        listH = 0f;
        shown = 0;
        for (int i = first; i < items.size(); i++) {
            float ih = heightOf(items.get(i));
            if (listH + ih > room + 0.01f) {
                break;
            }
            listH += ih;
            shown++;
        }
        // a heading never stands last without its rows
        if (shown > 1 && first + shown < items.size() && items.get(first + shown - 1).kind == Kind.HEADING) {
            shown--;
            listH -= HEAD;
        }
        overflow = shown < items.size();
        return new float[]{host.anchorRight() - WIDTH, top, WIDTH, fixed + Math.min(all, listH)};
    }

    @Override
    public void render(Gfx g, Ui ui, float x, float y, float w, float h) {
        // a tall list over the tiles and the live preview: a fully opaque surface, so nothing shows through it
        g.shadow(x, y, w, h, W.POPOVER_R, 0f, 4f, 4f, 14f, 0x59000000);
        g.round(x, y, w, h, W.POPOVER_R, Colors.SURFACE_2);
        g.stroke(x, y, w, h, W.POPOVER_R, g.px(), Colors.LINE_STRONG);
        g.rim(x, y, w, h, W.POPOVER_R, ThemeAccent.current());
        Txt.draw(g, Txt.tr("phase-core.configs.title"), x + 12f, y + 10f, Txt.SMALL, Colors.ASH);
        float ly = y + 24f;
        list(g, ui, x, ly, w);
        float ay = ly + listH + 7f;
        g.hline(x + 12f, ay, w - 24f, Colors.LINE);
        ay += 7f;
        switch (mode) {
            case LIST -> actions(g, ui, x + 10f, ay, w - 20f);
            case SAVE_AS, RENAME -> naming(g, ui, x + 12f, ay, w - 24f);
            case CONFIRM -> confirm(g, ui, x + 12f, ay, w - 24f);
        }
        if (error != null) {
            float ey = y + h - 11f - 13f;
            Icons.draw(g, Icon.LOCK, x + 16f, ey + 6f, 8f, Colors.DANGER_TEXT);
            Txt.draw(g, Txt.fit(g, error, Txt.SMALL, w - 36f), x + 24f, ey + (12f - Txt.height(g, Txt.SMALL)) / 2f, Txt.SMALL,
                    Colors.DANGER_TEXT);
        }
    }

    private void list(Gfx g, Ui ui, float x, float y, float w) {
        ui.scroll("configs#list", x, y, w, listH, amount -> {
            // bounds() keeps it from running past the end
            first = Math.max(0, first - (int) Math.signum(amount));
            return true;
        });
        String activeId = lib().activeId();
        boolean modified = !activeId.isEmpty() && lib().modified();
        float ry = y;
        for (int i = first; i < first + shown && i < items.size(); i++) {
            Item item = items.get(i);
            switch (item.kind) {
                case HEADING -> Txt.draw(g, item.label, x + 12f, ry + HEAD - 4f - Txt.height(g, Txt.SMALL), Txt.SMALL, Colors.ASH,
                        Weight.MEDIUM);
                case EMPTY -> Txt.draw(g, item.label, x + 12f, ry + (ROW - Txt.height(g, Txt.SMALL)) / 2f, Txt.SMALL, Colors.ASH);
                default -> row(g, ui, item, x, ry, w, item.config.id.equals(activeId), modified);
            }
            ry += heightOf(item);
        }
        if (overflow && items.size() > 0) {
            // where the visible part sits in the whole list
            float track = listH - 4f;
            float thumb = Math.max(14f, track * shown / items.size());
            float at = items.size() > shown ? (float) first / (items.size() - shown) : 0f;
            g.round(x + w - 5f, y + 2f, 2f, track, 1f, Colors.withAlpha(Colors.BONE, 0.06f));
            g.round(x + w - 5f, y + 2f + (track - thumb) * at, 2f, thumb, 1f, Colors.withAlpha(Colors.BONE, 0.22f));
        }
    }

    private void row(Gfx g, Ui ui, Item item, float x, float ry, float w, boolean on, boolean modified) {
        NamedConfig c = item.config;
        String id = "configs#" + c.id;
        float hv = ui.hover(id);
        g.round(x + 5f, ry, w - 10f, ROW, 5f, Colors.withAlpha(Colors.BONE, 0.06f * hv + (on ? 0.05f : 0f)));
        int accent = ThemeAccent.current();
        Icons.draw(g, item.kind == Kind.BUILT_IN ? Icon.MOON : Icon.LAYERS, x + 15f, ry + ROW / 2f, 9f, on ? accent : Colors.ASH);
        float right = x + w - 12f;
        boolean own = item.kind == Kind.OWN;
        if (own) {
            W.close(ui, g, id + "#del", right - 15f, ry + 3.5f, 15f, Icon.CLOSE, () -> ask(c));
            right -= 19f;
        }
        float ty = ry + (ROW - Txt.height(g, Txt.SMALL)) / 2f;
        String note;
        if (on) {
            Icons.draw(g, Icon.CHECK, right - 5f, ry + ROW / 2f, 9f, accent);
            right -= 14f;
            note = modified ? Txt.tr("phase-core.configs.modified") : "";
        } else {
            note = item.count;
        }
        float noteW = note.isEmpty() ? 0f : Txt.width(g, note, Txt.SMALL) + 6f;
        if (!note.isEmpty()) {
            Txt.drawRight(g, note, right, ty, Txt.SMALL, on ? Colors.DUST : Colors.ASH);
        }
        String name = Txt.fit(g, item.label, Txt.BODY, right - noteW - (x + 25f));
        Txt.draw(g, name, x + 25f, ry + (ROW - Txt.height(g, Txt.BODY)) / 2f, Txt.BODY, on ? Colors.BONE : Colors.DUST);
        ui.click(id, x + 5f, ry, w - 10f - (own ? 22f : 0f), ROW, () -> load(c));
    }

    private void actions(Gfx g, Ui ui, float x, float y, float w) {
        ConfigLibrary lib = lib();
        boolean own = lib.activeIsOwn();
        boolean modified = own && lib.modified();
        float cw = (w - GAP) / 2f;
        action(g, ui, "configs#save_as", x, y, cw, Icon.PLUS, "phase-core.configs.save_as", true, () -> name(Mode.SAVE_AS));
        action(g, ui, "configs#update", x + cw + GAP, y, cw, Icon.REFRESH, "phase-core.configs.update", modified, this::update);
        y += ACTION_H + GAP;
        action(g, ui, "configs#rename", x, y, cw, Icon.EDIT, "phase-core.configs.rename", own, () -> name(Mode.RENAME));
        action(g, ui, "configs#delete", x + cw + GAP, y, cw, Icon.CLOSE, "phase-core.configs.delete", own,
                () -> lib.active().ifPresent(this::ask));
        y += ACTION_H + GAP;
        action(g, ui, "configs#copy", x, y, cw, Icon.COPY, "phase-core.configs.copy", true, this::copy);
        action(g, ui, "configs#paste", x + cw + GAP, y, cw, Icon.PASTE, "phase-core.configs.paste", true, this::paste);
    }

    /** A menu action: icon and label, a fill only on hover; dimmed and silent when it cannot be used now. */
    private static void action(Gfx g, Ui ui, String id, float x, float y, float w, Icon icon, String key, boolean enabled,
                               Runnable run) {
        float hv = enabled ? ui.hover(id) : 0f;
        g.round(x, y, w, ACTION_H, 5f, Colors.withAlpha(Colors.BONE, 0.035f + 0.06f * hv));
        int color = enabled ? Colors.lerp(Colors.DUST, Colors.BONE, hv) : Colors.withAlpha(Colors.ASH, 0.5f);
        float cy = y + ACTION_H / 2f;
        Icons.draw(g, icon, x + 11f, cy, 9f, color);
        String label = Txt.fit(g, Txt.tr(key), Txt.SMALL, w - 26f, Weight.MEDIUM);
        Txt.draw(g, label, x + 20f, cy - Txt.height(g, Txt.SMALL) / 2f, Txt.SMALL, color, Weight.MEDIUM);
        if (enabled) {
            ui.click(id, x, y, w, ACTION_H, run);
        }
    }

    private void naming(Gfx g, Ui ui, float x, float y, float w) {
        String label = Txt.tr(mode == Mode.SAVE_AS ? "phase-core.configs.save_as" : "phase-core.configs.rename");
        Txt.draw(g, label, x, y, Txt.SMALL, Colors.ASH);
        float fy = y + 12f;
        float fh = 23f;
        int accent = ThemeAccent.current();
        g.round(x, fy, w, fh, 5f, Colors.withAlpha(Colors.BONE, 0.05f));
        g.stroke(x, fy, w, fh, 5f, g.px(), Colors.withAlpha(accent, 0.6f));
        float ty = fy + (fh - Txt.height(g, Txt.BODY)) / 2f;
        if (text.isEmpty()) {
            Txt.draw(g, Txt.tr("phase-core.configs.name_hint"), x + 8f, ty, Txt.BODY, Colors.ASH);
        }
        String shownText = text;
        while (!shownText.isEmpty() && Txt.width(g, shownText, Txt.BODY) > w - 20f) {
            shownText = shownText.substring(shownText.offsetByCodePoints(0, 1));
        }
        Txt.draw(g, shownText, x + 8f, ty, Txt.BODY, Colors.BONE);
        if (Motion.reduced() || Motion.millis() % 1000 < 560) {
            float caret = x + 8f + Txt.width(g, shownText, Txt.BODY) + 1f;
            g.rect(caret, ty - 1f, g.px() * 1.5f, Txt.height(g, Txt.BODY) + 2f, Colors.BONE);
        }
        float by = fy + fh + 7f;
        float bw = (w - 6f) / 2f;
        W.primary(ui, g, "configs#name_ok", x, by, bw, W.BUTTON_H, Txt.tr("phase-core.configs.save"), null,
                NamedConfig.validName(text), this::commitName);
        W.secondary(ui, g, "configs#name_cancel", x + bw + 6f, by, bw, W.BUTTON_H, Txt.tr("phase-core.configs.cancel"), null,
                true, this::back);
    }

    private void confirm(Gfx g, Ui ui, float x, float y, float w) {
        String question = Txt.tr("phase-core.configs.delete_confirm", target == null ? "" : target.name);
        Txt.draw(g, Txt.fit(g, question, Txt.BODY, w), x, y + (14f - Txt.height(g, Txt.BODY)) / 2f, Txt.BODY, Colors.BONE);
        float by = y + 14f + 7f;
        float bw = (w - 6f) / 2f;
        W.danger(ui, g, "configs#del_ok", x, by, bw, W.BUTTON_H, Txt.tr("phase-core.configs.delete"), null, this::delete);
        W.secondary(ui, g, "configs#del_cancel", x + bw + 6f, by, bw, W.BUTTON_H, Txt.tr("phase-core.configs.cancel"), null,
                true, this::back);
    }

    // ---- actions ------------------------------------------------------------------------------------

    private void changed() {
        itemsStale = true;
        host.configChanged();
    }

    private void back() {
        mode = Mode.LIST;
        text = "";
        target = null;
        error = null;
    }

    /** Loads a config as one step of the undo history. */
    private void load(NamedConfig c) {
        ConfigLibrary lib = lib();
        NamedConfig before = lib.liveState();
        String beforeId = lib.activeId();
        String name = title(c);
        host.undo().push(Txt.tr("phase-core.pult.undo.config", name), () -> {
            lib.restore(before, beforeId);
            changed();
        });
        lib.load(c);
        error = null;
        changed();
        host.toast(Txt.tr("phase-core.configs.loaded", name));
    }

    private void name(Mode next) {
        mode = next;
        error = null;
        text = next == Mode.RENAME ? lib().active().map(c -> c.name).orElse("") : "";
    }

    private void commitName() {
        String name = text.strip();
        if (!NamedConfig.validName(name)) {
            error = Txt.tr("phase-core.configs.error.name");
            return;
        }
        try {
            NamedConfig saved = mode == Mode.RENAME ? lib().rename(name) : lib().saveAs(name);
            host.toast(Txt.tr(mode == Mode.RENAME ? "phase-core.configs.renamed" : "phase-core.configs.saved", saved.name));
            back();
            changed();
        } catch (ConfigStore.FullException e) {
            error = Txt.tr("phase-core.configs.error.full");
        } catch (IOException | RuntimeException e) {
            error = Txt.tr("phase-core.configs.error.write");
        }
    }

    private void update() {
        try {
            NamedConfig saved = lib().update();
            host.toast(Txt.tr("phase-core.configs.updated", saved.name));
            error = null;
            changed();
        } catch (IOException e) {
            error = Txt.tr("phase-core.configs.error.write");
        }
    }

    private void ask(NamedConfig c) {
        target = c;
        mode = Mode.CONFIRM;
        error = null;
    }

    private void delete() {
        NamedConfig c = target;
        if (c == null || c.builtIn) {
            back();
            return;
        }
        try {
            lib().delete(c.id);
            host.toast(Txt.tr("phase-core.configs.deleted", c.name));
            back();
            changed();
        } catch (IOException e) {
            error = Txt.tr("phase-core.configs.error.write");
        }
    }

    private void copy() {
        ConfigLibrary lib = lib();
        String name = lib.active().map(ConfigsPopover::title).orElseGet(() -> Txt.tr("phase-core.pult.config.own"));
        try {
            MinecraftClient.getInstance().keyboard.setClipboard(lib.exportCode(name));
            host.toast(Txt.tr("phase-core.configs.copied", name));
            error = null;
        } catch (ShareCode.Invalid e) {
            error = Txt.tr(e.problem.messageKey());
        }
    }

    private void paste() {
        String code = MinecraftClient.getInstance().keyboard.getClipboard();
        try {
            NamedConfig saved = lib().importCode(code);
            load(saved);
            host.toast(Txt.tr("phase-core.configs.pasted", saved.name));
        } catch (ShareCode.Invalid e) {
            error = Txt.tr(e.problem.messageKey());
        } catch (ConfigStore.FullException e) {
            error = Txt.tr("phase-core.configs.error.full");
        } catch (IOException | RuntimeException e) {
            error = Txt.tr("phase-core.configs.error.write");
        }
        changed();
    }

    // ---- keyboard ---------------------------------------------------------------------------------

    /** A key while the popover is open; true when it was used. */
    boolean key(int keyCode, int modifiers) {
        boolean ctrl = (modifiers & GLFW.GLFW_MOD_CONTROL) != 0;
        if (mode == Mode.CONFIRM && (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER)) {
            delete();
            return true;
        }
        if (!typing()) {
            return false;
        }
        switch (keyCode) {
            case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> commitName();
            case GLFW.GLFW_KEY_BACKSPACE -> text = ctrl || text.isEmpty() ? ""
                    : text.substring(0, text.offsetByCodePoints(text.length(), -1));
            case GLFW.GLFW_KEY_V -> {
                if (ctrl) {
                    String clip = MinecraftClient.getInstance().keyboard.getClipboard();
                    for (int i = 0; clip != null && i < clip.length(); i++) {
                        type(clip.charAt(i));
                    }
                }
            }
            default -> {
            }
        }
        // the name field keeps every key, Ctrl+Z included, while it has the keyboard
        return true;
    }

    /** A typed character for the name field; true when used. */
    boolean type(char chr) {
        if (!typing()) {
            return false;
        }
        if (!Character.isISOControl(chr) && text.codePointCount(0, text.length()) < NamedConfig.MAX_NAME
                && !(Character.isHighSurrogate(chr) && text.codePointCount(0, text.length()) >= NamedConfig.MAX_NAME - 1)) {
            text = text + chr;
            if (error != null && NamedConfig.validName(text)) {
                error = null;
            }
        }
        return true;
    }
}
