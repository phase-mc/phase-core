package dev.phasecore.ui.settings;

import dev.phasecore.engine.ShaderEngine;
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
import net.minecraft.util.Util;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

/**
 * Native Phase Shaders section: top bar (enable switch, search, Open folder, Apply), one-click
 * shaderpack list with active indicator and Pack options › button, or an honest empty state when
 * the active profile runs without the shader pipeline.
 */
final class ShaderList implements Form.Block {
    private static final float BAR_H = 34f;
    private static final float BAR_GAP = 10f;
    private static final float HEAD_H = 28f;
    private static final float ROW_H = 34f;
    private static final long SCAN_MS = 2_500L;

    private final SettingsScreen s;
    private boolean initialized;
    private boolean appliedEnabled;
    private String appliedPack = "";
    private boolean pendingEnabled;
    private String pendingPack = "";
    private List<String> packs = List.of();
    private long lastScanAt;

    ShaderList(SettingsScreen s) {
        this.s = s;
    }

    boolean available() {
        return ShaderEngine.available();
    }

    private void syncIfNeeded() {
        long now = System.currentTimeMillis();
        MinecraftClient mc = MinecraftClient.getInstance();
        Path gameDir = mc != null ? mc.runDirectory.toPath() : null;
        if (!initialized) {
            appliedEnabled = ShaderEngine.areShadersEnabled();
            appliedPack = ShaderEngine.currentPackName();
            pendingEnabled = appliedEnabled;
            pendingPack = appliedPack;
            packs = ShaderEngine.listPacks(gameDir);
            lastScanAt = now;
            initialized = true;
            return;
        }
        if (now - lastScanAt >= SCAN_MS) {
            packs = ShaderEngine.listPacks(gameDir);
            lastScanAt = now;
            if (!dirty()) {
                appliedEnabled = ShaderEngine.areShadersEnabled();
                appliedPack = ShaderEngine.currentPackName();
                pendingEnabled = appliedEnabled;
                pendingPack = appliedPack;
            }
        }
    }

    private boolean dirty() {
        return pendingEnabled != appliedEnabled || !Objects.equals(pendingPack, appliedPack);
    }

    void close() {
        if (initialized && available() && dirty()) {
            ShaderEngine.apply(pendingEnabled, pendingPack);
        }
        initialized = false;
    }

    private void apply() {
        if (!available() || !dirty()) {
            return;
        }
        ShaderEngine.ApplyResult res = ShaderEngine.apply(pendingEnabled, pendingPack);
        appliedEnabled = ShaderEngine.areShadersEnabled();
        appliedPack = ShaderEngine.currentPackName();
        pendingEnabled = appliedEnabled;
        pendingPack = appliedPack;
        s.showToast(Txt.tr(res.ok() ? "phase-core.settings.shaders.applied" : "phase-core.settings.shaders.failed"));
    }

    private void openFolder() {
        MinecraftClient mc = MinecraftClient.getInstance();
        Path dir = ShaderEngine.ensureShaderpacksDir(mc != null ? mc.runDirectory.toPath() : null);
        Util.getOperatingSystem().open(dir.toFile());
    }

    private List<String> filtered() {
        String q = s.pageQuery();
        if (q.isEmpty()) {
            return packs;
        }
        return SettingsSearch.filter(q, packs, ShaderEngine::cleanDisplayName, p -> p);
    }

    @Override
    public float height(Gfx g, float w) {
        if (!available()) {
            return 146f + Form.SECTION_GAP;
        }
        syncIfNeeded();
        List<String> list = filtered();
        float listBody = list.isEmpty() ? 64f : list.size() * ROW_H + 8f;
        return BAR_H + BAR_GAP + HEAD_H + listBody + Form.SECTION_GAP;
    }

    @Override
    public void render(Gfx g, Ui ui, float x, float y, float w) {
        if (!available()) {
            renderUnavailable(g, ui, x, y, w);
            return;
        }
        syncIfNeeded();
        renderToolbar(g, ui, x, y, w);
        renderPackCard(g, ui, x, y + BAR_H + BAR_GAP, w);
    }

    private void renderUnavailable(Gfx g, Ui ui, float x, float y, float w) {
        float h = 146f;
        g.panel(x, y, w, h, Form.CARD_R, Colors.withAlpha(Colors.SURFACE_2, 0.85f), Colors.LINE);
        float cx = x + w / 2f;
        g.glow(cx, y + 32f, 28f, 28f, Colors.withAlpha(ThemeAccent.current(), 0.22f));
        g.round(cx - 16f, y + 16f, 32f, 32f, W.CHIP_R + 2f, Colors.withAlpha(ThemeAccent.current(), 0.14f));
        g.stroke(cx - 16f, y + 16f, 32f, 32f, W.CHIP_R + 2f, g.px(), Colors.withAlpha(ThemeAccent.current(), 0.35f));
        Icons.draw(g, Icon.SUN, cx, y + 32f, 16f, Colors.BONE);

        String title = Txt.tr("phase-core.settings.shaders.inactive.title");
        Txt.drawCenter(g, Txt.bold(title), cx, y + 58f, Txt.BODY, Colors.BONE);

        List<String> lines = Txt.wrap(g, Txt.tr("phase-core.settings.shaders.inactive.body"), Txt.SMALL, Math.min(w - 36f, 390f), 2);
        float ly = y + 73f;
        for (String line : lines) {
            Txt.drawCenter(g, line, cx, ly, Txt.SMALL, Colors.DUST);
            ly += 11f;
        }

        String folder = Txt.tr("phase-core.settings.packs.folder");
        float bw = W.labelWidth(g, folder, Icon.FOLDER, Txt.BODY) + 26f;
        W.secondary(ui, g, "shaders#empty_folder", cx - bw / 2f, y + h - 16f - W.BUTTON_H, bw, W.BUTTON_H,
                folder, Icon.FOLDER, true, this::openFolder);
    }

    private void renderToolbar(Gfx g, Ui ui, float x, float y, float w) {
        g.panel(x, y, w, BAR_H, Form.CARD_R, Colors.withAlpha(Colors.SURFACE_2, 0.68f), Colors.LINE);
        float pad = 10f;
        float cy = y + BAR_H / 2f;

        // Left: master switch + label
        String toggleId = "shaders#master";
        W.drawSwitch(ui, g, toggleId, x + pad, cy - W.SWITCH_H / 2f, pendingEnabled);
        String toggleLabel = Txt.tr("phase-core.settings.shaders.toggle");
        float tx = x + pad + W.SWITCH_W + 7f;
        Txt.draw(g, toggleLabel, tx, cy - Txt.height(g, Txt.BODY) / 2f, Txt.BODY, Colors.BONE, Weight.MEDIUM);
        float leftEnd = tx + Txt.width(g, toggleLabel, Txt.BODY, Weight.MEDIUM);
        ui.click(toggleId, x + 4f, y + 4f, leftEnd - x + 2f, BAR_H - 8f, () -> {
            pendingEnabled = !pendingEnabled;
            if (pendingEnabled && pendingPack.isEmpty() && !packs.isEmpty()) {
                pendingPack = packs.get(0);
            }
        });

        // Right: Apply + Open folder
        float bh = 20f;
        float by = cy - bh / 2f;
        String apply = Txt.tr("phase-core.settings.packs.apply");
        float aw = W.labelWidth(g, apply, Icon.CHECK, Txt.BODY) + 22f;
        float rx = x + w - pad - aw;
        W.primary(ui, g, "shaders#apply", rx, by, aw, bh, apply, Icon.CHECK, dirty(), this::apply);

        String folder = Txt.tr("phase-core.settings.packs.folder");
        float fw = W.labelWidth(g, folder, Icon.FOLDER, Txt.BODY) + 20f;
        rx -= fw + 6f;
        W.secondary(ui, g, "shaders#folder", rx, by, fw, bh, folder, Icon.FOLDER, true, this::openFolder);

        // Middle: search field
        float free = rx - leftEnd - 16f;
        if (free >= 72f) {
            float sw = Math.min(200f, free);
            s.pageSearch(g, rx - 8f - sw, by, sw);
        }
    }

    private void renderPackCard(Gfx g, Ui ui, float x, float y, float w) {
        List<String> list = filtered();
        float bodyH = list.isEmpty() ? 64f : list.size() * ROW_H + 8f;
        float h = HEAD_H + bodyH;
        g.panel(x, y, w, h, Form.CARD_R, Colors.withAlpha(Colors.SURFACE_2, 0.85f), Colors.LINE);

        String head = Txt.tr("phase-core.settings.shaders.installed");
        Txt.draw(g, head, x + 12f, y + 10f, Txt.BODY, Colors.BONE, Weight.SEMIBOLD);
        float hw = Txt.width(g, head, Txt.BODY, Weight.SEMIBOLD);
        W.badge(g, x + 12f + hw + 6f, y + 9f, Integer.toString(packs.size()), Colors.LINE, Colors.DUST);
        String hint = Txt.tr("phase-core.settings.shaders.pick_hint");
        Txt.drawRight(g, Txt.fit(g, hint, Txt.SMALL, w * 0.45f), x + w - 12f, y + 11f, Txt.SMALL, Colors.DUST);
        g.hline(x + 10f, y + HEAD_H - 1f, w - 20f, Colors.LINE);

        if (packs.isEmpty()) {
            Form.empty(g, x, y + HEAD_H - 6f, w, Txt.tr("phase-core.settings.shaders.empty"),
                    Txt.tr("phase-core.settings.shaders.empty_hint"));
            return;
        }
        if (list.isEmpty()) {
            Form.empty(g, x, y + HEAD_H - 6f, w, Txt.tr("phase-core.clickgui.nothing"),
                    Txt.tr("phase-core.settings.search_empty"));
            return;
        }

        float ry = y + HEAD_H + 4f;
        for (String pack : list) {
            renderPackRow(g, ui, pack, x + 6f, ry, w - 12f);
            ry += ROW_H;
        }
    }

    private void renderPackRow(Gfx g, Ui ui, String pack, float x, float y, float w) {
        String id = "shader#" + pack;
        float hv = ui.hover(id);
        boolean liveActive = appliedEnabled && pack.equals(appliedPack);
        boolean selected = pendingEnabled && pack.equals(pendingPack);

        int fill = selected ? Colors.withAlpha(ThemeAccent.current(), 0.11f + 0.04f * hv)
                : Colors.fade(Colors.withAlpha(Colors.BONE, 0.04f), hv);
        g.round(x, y + 1f, w, ROW_H - 2f, W.CHIP_R + 1f, fill);
        if (selected || liveActive) {
            int edge = selected ? Colors.withAlpha(ThemeAccent.current(), 0.65f) : Colors.LINE_STRONG;
            g.stroke(x, y + 1f, w, ROW_H - 2f, W.CHIP_R + 1f, g.px(), edge);
        }

        float is = ROW_H - 10f;
        g.round(x + 5f, y + 5f, is, is, W.CHIP_R, selected ? Colors.withAlpha(ThemeAccent.current(), 0.18f) : Colors.withAlpha(Colors.BONE, 0.04f));
        Icons.draw(g, Icon.SUN, x + 5f + is / 2f, y + ROW_H / 2f, 12f, selected ? ThemeAccent.current() : Colors.BONE);

        float rightEdge = x + w - 8f;
        if (liveActive) {
            String opts = Txt.tr("phase-core.settings.shaders.pack_options");
            float ow = W.labelWidth(g, opts, null, Txt.BODY) + 18f;
            rightEdge -= ow;
            W.secondary(ui, g, id + "#opts", rightEdge, y + (ROW_H - W.SMALL_H) / 2f, ow, W.SMALL_H, opts, null, true, () -> {
                if (!ShaderEngine.openPackSettings(s.mc(), s)) {
                    s.showToast(Txt.tr("phase-core.settings.shaders.no_options"));
                }
            });
            rightEdge -= 8f;
        }

        float tx = x + 5f + is + 9f;
        float room = Math.max(40f, rightEdge - tx - 6f);
        String display = ShaderEngine.cleanDisplayName(pack);
        float badgeSpace = 0f;
        if (liveActive) {
            String activeBadge = Txt.tr("phase-core.settings.shaders.active");
            badgeSpace = Txt.width(g, activeBadge, Txt.SMALL) + 18f;
        } else if (selected && dirty()) {
            String pendingBadge = Txt.tr("phase-core.settings.shaders.staged");
            badgeSpace = Txt.width(g, pendingBadge, Txt.SMALL) + 12f;
        }
        String fitted = Txt.fit(g, display, Txt.BODY, Math.max(30f, room - badgeSpace), Weight.MEDIUM);
        Txt.draw(g, fitted, tx, y + 8f, Txt.BODY, Colors.BONE, Weight.MEDIUM);
        float nw = Txt.width(g, fitted, Txt.BODY, Weight.MEDIUM);

        if (liveActive) {
            W.dot(g, tx + nw + 8f, y + 10.5f, Colors.OK, true);
            W.badge(g, tx + nw + 14f, y + 6f, Txt.tr("phase-core.settings.shaders.active"),
                    Colors.withAlpha(Colors.OK, 0.16f), Colors.OK);
        } else if (selected && dirty()) {
            W.badge(g, tx + nw + 6f, y + 6f, Txt.tr("phase-core.settings.shaders.staged"),
                    Colors.withAlpha(ThemeAccent.current(), 0.20f), Colors.BONE);
        }

        String kind = Txt.tr(pack.toLowerCase(java.util.Locale.ROOT).endsWith(".zip")
                ? "phase-core.settings.shaders.kind_zip"
                : "phase-core.settings.shaders.kind_folder");
        Txt.draw(g, Txt.fit(g, kind, Txt.SMALL, room), tx, y + 20f, Txt.SMALL, Colors.DUST);

        float clickW = rightEdge - x;
        ui.click(id, x, y + 1f, clickW, ROW_H - 2f, () -> {
            pendingPack = pack;
            pendingEnabled = true;
        });
    }
}
