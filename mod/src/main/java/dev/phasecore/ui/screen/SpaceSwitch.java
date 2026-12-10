package dev.phasecore.ui.screen;

import dev.phasecore.module.Module;
import dev.phasecore.module.ModuleCategory;
import dev.phasecore.module.setting.Setting;
import dev.phasecore.policy.BlockReason;
import dev.phasecore.ui.Ui;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.core.ThemeAccent;
import dev.phasecore.ui.render.FontTiers.Weight;
import dev.phasecore.ui.render.Gfx;
import dev.phasecore.ui.render.Icons;
import dev.phasecore.ui.render.Icons.Icon;
import dev.phasecore.ui.render.Txt;

import java.util.List;
import java.util.function.Consumer;

/**
 * Switches between the spaces of the Pult: the categories down its left side, each with an icon and the number of
 * its modules. The active one has a soft fill and an accent bar on the left. At the bottom an honest line says how
 * many functions the server has limited here.
 */
final class SpaceSwitch {
    static final ModuleCategory[] CATEGORIES = ModuleCategory.values();
    static final Icon[] ICONS = {Icon.SWORDS, Icon.PERSON, Icon.SUN, Icon.HUD, Icon.TOOL, Icon.SLIDERS};
    private static final float ITEM_H = 25f;
    private static final float PAD = 7f;

    private final String[] ids = new String[CATEGORIES.length];
    private final String[] counts = new String[CATEGORIES.length];
    private final int[] countValues = new int[CATEGORIES.length];
    private final String[] names = new String[CATEGORIES.length];
    private List<String> serverLines = List.of();
    private int serverState = Integer.MIN_VALUE;
    private int epoch = -1;
    private float linesW = -1f;

    SpaceSwitch() {
        for (int i = 0; i < CATEGORIES.length; i++) {
            ids[i] = "rail#" + CATEGORIES[i].id();
            countValues[i] = -1;
        }
    }

    static Icon icon(ModuleCategory c) {
        return ICONS[c.ordinal()];
    }

    /** A block that comes from the server or world (not from the system, like "only on Windows"). */
    static boolean byServer(BlockReason reason) {
        return reason == BlockReason.SERVER || reason == BlockReason.HIDDEN_INFO;
    }

    /** Modules and single options the server holds back now. */
    static int restricted(List<Module> modules) {
        int n = 0;
        for (int i = 0; i < modules.size(); i++) {
            Module m = modules.get(i);
            if (byServer(m.blocked())) {
                n++;
            }
            List<Setting<?>> settings = m.settings();
            for (int j = 0; j < settings.size(); j++) {
                if (byServer(settings.get(j).blocked())) {
                    n++;
                }
            }
        }
        return n;
    }

    /**
     * @param active the open category; null while a search shows results from all of them
     * @param moduleCounts modules per category (by ordinal); a negative count is not shown
     * @param restricted functions the server limits in this world
     */
    void draw(Ui ui, Gfx g, float x, float y, float w, float h, ModuleCategory active, int[] moduleCounts, int restricted,
              boolean inWorld, Consumer<ModuleCategory> pick) {
        if (epoch != Txt.epoch()) {
            epoch = Txt.epoch();
            for (int i = 0; i < CATEGORIES.length; i++) {
                names[i] = Txt.tr(CATEGORIES[i].translationKey());
            }
            serverState = Integer.MIN_VALUE;
        }
        float iy = y + 10f;
        float iw = w - PAD * 2f;
        int accent = ThemeAccent.current();
        for (int i = 0; i < CATEGORIES.length; i++) {
            ModuleCategory c = CATEGORIES[i];
            float ix = x + PAD;
            float hv = ui.hover(ids[i]);
            boolean on = c == active;
            float fill = on ? 0.07f : 0.04f * hv;
            if (fill > 0.002f) {
                g.round(ix, iy, iw, ITEM_H, 6f, Colors.withAlpha(Colors.BONE, fill));
            }
            if (on) {
                g.rect(g.snap(ix), g.snap(iy + 5f), Math.max(g.px(), 1f), ITEM_H - 10f, accent);
            }
            int color = on ? Colors.BONE : Colors.lerp(Colors.DUST, Colors.BONE, hv);
            Icons.draw(g, ICONS[i], ix + 12f, iy + ITEM_H / 2f, 10.5f, color);
            String name = Txt.fit(g, names[i], Txt.BODY, iw - 24.5f - 18f, Weight.MEDIUM);
            Txt.draw(g, name, ix + 24.5f, iy + (ITEM_H - Txt.height(g, Txt.BODY)) / 2f, Txt.BODY, color, Weight.MEDIUM);
            int n = moduleCounts[i];
            if (n >= 0) {
                if (n != countValues[i]) {
                    countValues[i] = n;
                    counts[i] = Integer.toString(n);
                }
                float cw = Txt.monoWidth(g, counts[i], 0.78f);
                Txt.mono(g, counts[i], ix + iw - 7f - cw, iy + (ITEM_H - Txt.height(g, 0.78f)) / 2f, 0.78f, Colors.ASH);
            }
            ui.click(ids[i], ix, iy, iw, ITEM_H, () -> pick.accept(c));
            iy += ITEM_H + 1.5f;
        }
        server(g, x + PAD + 5f, y + h, w - PAD * 2f - 8f, restricted, inWorld);
    }

    /** The bottom line about the server, wrapped once per change of text or width. */
    private void server(Gfx g, float x, float bottom, float w, int restricted, boolean inWorld) {
        int state = inWorld ? restricted : -1;
        if (state != serverState || Math.abs(linesW - w) > 0.01f) {
            serverState = state;
            linesW = w;
            String text = !inWorld ? Txt.tr("phase-core.pult.server.menu")
                    : restricted == 0 ? Txt.tr("phase-core.pult.server.none")
                    : Txt.tr("phase-core.pult.server.some", restricted);
            serverLines = Txt.wrap(g, text, Txt.SMALL, w, 4);
        }
        float lh = 11f;
        float ly = bottom - 9f - serverLines.size() * lh + (lh - Txt.height(g, Txt.SMALL));
        int color = restricted > 0 ? Colors.DUST : Colors.ASH;
        for (String line : serverLines) {
            Txt.draw(g, line, x, ly, Txt.SMALL, color);
            ly += lh;
        }
    }
}
