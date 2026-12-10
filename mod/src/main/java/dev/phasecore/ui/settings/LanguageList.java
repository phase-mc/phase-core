package dev.phasecore.ui.settings;

import dev.phasecore.sync.LanguageSync;
import dev.phasecore.ui.Ui;
import dev.phasecore.ui.W;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.core.ThemeAccent;
import dev.phasecore.ui.render.FontTiers.Weight;
import dev.phasecore.ui.render.Gfx;
import dev.phasecore.ui.render.Icons;
import dev.phasecore.ui.render.Icons.Icon;
import dev.phasecore.ui.render.Txt;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.resource.language.LanguageDefinition;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Compact list of game languages, filtered by the page search. Russian and English come first: they are
 * the languages of Phase Core and reach the launcher through launcher-sync.json.
 */
final class LanguageList implements Form.Block {
    private static final float ROW = 24f;
    private final SettingsScreen s;

    LanguageList(SettingsScreen s) {
        this.s = s;
    }

    private record Lang(String code, String name, String region) {
    }

    private List<Lang> list() {
        List<Lang> out = new ArrayList<>();
        List<Lang> rest = new ArrayList<>();
        for (Map.Entry<String, LanguageDefinition> e : MinecraftClient.getInstance().getLanguageManager().getAllLanguages().entrySet()) {
            Lang l = new Lang(e.getKey(), e.getValue().name(), e.getValue().region());
            if (l.code.equals("ru_ru") || l.code.equals("en_us")) {
                out.add(l);
            } else {
                rest.add(l);
            }
        }
        out.sort((a, b) -> a.code.equals("ru_ru") ? -1 : b.code.equals("ru_ru") ? 1 : 0);
        out.addAll(rest);
        String q = s.pageQuery();
        if (q.isEmpty()) {
            return out;
        }
        return SettingsSearch.filter(q, out, Lang::name, l -> l.region + " " + l.code);
    }

    private int columns(float w) {
        return w >= 520f ? 2 : 1;
    }

    @Override
    public float height(Gfx g, float w) {
        int n = list().size();
        if (n == 0) {
            return 90f;
        }
        int cols = columns(w);
        int rows = (n + cols - 1) / cols;
        return 20f + rows * ROW + Form.SECTION_GAP;
    }

    @Override
    public void render(Gfx g, Ui ui, float x, float y, float w) {
        List<Lang> list = list();
        if (list.isEmpty()) {
            Form.empty(g, x, y, w, Txt.tr("phase-core.clickgui.nothing"), Txt.tr("phase-core.settings.language.none"));
            return;
        }
        float h = height(g, w) - Form.SECTION_GAP;
        g.panel(x, y, w, h, Form.CARD_R, Colors.withAlpha(Colors.SURFACE_2, 0.85f), Colors.LINE);
        MinecraftClient mc = MinecraftClient.getInstance();
        String current = mc.options.language;
        int cols = columns(w);
        float colW = (w - 20f - (cols - 1) * 12f) / cols;
        int perCol = (list.size() + cols - 1) / cols;
        for (int i = 0; i < list.size(); i++) {
            Lang l = list.get(i);
            int col = i / perCol;
            int row = i % perCol;
            float rx = x + 10f + col * (colW + 12f);
            float ry = y + 10f + row * ROW;
            String id = "lang#" + l.code;
            boolean active = l.code.equals(current);
            float hv = ui.hover(id);
            g.round(rx, ry + 1f, colW, ROW - 2f, W.CHIP_R, Colors.withAlpha(Colors.BONE, 0.05f * hv + (active ? 0.06f : 0f)));
            if (active) {
                g.stroke(rx, ry + 1f, colW, ROW - 2f, W.CHIP_R, g.px(), Colors.withAlpha(ThemeAccent.current(), 0.8f));
            }
            float ty = ry + (ROW - Txt.height(g, Txt.BODY)) / 2f;
            String region = l.region;
            float regW = Math.min(colW * 0.45f, Txt.width(g, region, Txt.SMALL));
            Txt.draw(g, Txt.fit(g, l.name, Txt.BODY, colW - regW - 44f, Weight.MEDIUM), rx + 10f, ty, Txt.BODY,
                    active ? Colors.BONE : Colors.lerp(Colors.DUST, Colors.BONE, hv), Weight.MEDIUM);
            Txt.drawRight(g, Txt.fit(g, region, Txt.SMALL, colW * 0.45f), rx + colW - (active ? 24f : 10f),
                    ry + (ROW - Txt.height(g, Txt.SMALL)) / 2f, Txt.SMALL, Colors.DUST);
            if (active) {
                Icons.draw(g, Icon.CHECK, rx + colW - 13f, ry + ROW / 2f, 9f, ThemeAccent.current());
            }
            ui.click(id, rx, ry + 1f, colW, ROW - 2f, () -> choose(mc, l.code));
        }
    }

    /** Any language; RU and EN reach launcher-sync.json through LanguageSync.tick, like the vanilla screen. */
    private static void choose(MinecraftClient mc, String code) {
        LanguageSync.chooseGame(mc, code);
    }
}
