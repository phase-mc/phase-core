package dev.phasecore.ui.screen;

import dev.phasecore.PhaseCoreClient;
import dev.phasecore.compat.GuiPose;
import dev.phasecore.skin.LauncherLibrary;
import dev.phasecore.skin.LocalSkin;
import dev.phasecore.skin.SkinPathPolicy;
import dev.phasecore.skin.SkinSettings;
import dev.phasecore.skin.TextureLoader;
import dev.phasecore.ui.Ui;
import dev.phasecore.ui.W;
import dev.phasecore.ui.core.Anim;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.core.ThemeAccent;
import dev.phasecore.ui.player.PlayerPreview;
import dev.phasecore.ui.player.PreviewDrag;
import dev.phasecore.ui.render.Gfx;
import dev.phasecore.ui.render.Icons;
import dev.phasecore.ui.render.Icons.Icon;
import dev.phasecore.ui.render.Txt;
import net.minecraft.resources.ResourceLocation;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Wardrobe: 3D preview in the middle, categories on the left, the launcher's skins and the Phase capes
 * on the right. A click applies at once and is saved to skin.json.
 */
public final class WardrobePanel {
    private static final int LOADS_PER_FRAME = 3;

    private final PhaseScreen screen;
    private final PlayerPreview preview = new PlayerPreview(-22f);
    private final PreviewDrag drag = new PreviewDrag(preview);
    private int category;
    private LauncherLibrary.Skins skins;
    private LauncherLibrary.Capes capes;
    private final Map<String, ResourceLocation> thumbs = new HashMap<>();
    private final List<ResourceLocation> owned = new ArrayList<>();
    private final Set<String> failed = new HashSet<>();
    private boolean loaded;
    private float scroll;
    private final Anim scrollAnim = Anim.move(0f, 220f);
    private final Anim tabFade = Anim.fade(1f, 120f);
    private float maxScroll;
    private static final float SCROLLBAR_GUTTER = 7f;
    private static final float SCROLLBAR_W = 3f;

    private record Item(String key, String name, Icon icon, boolean active, Runnable select, ResourceLocation thumb, boolean cape,
                        boolean slim) {
    }

    public WardrobePanel(PhaseScreen screen) {
        this.screen = screen;
    }

    private void ensureLoaded() {
        if (loaded) {
            return;
        }
        loaded = true;
        Optional<Path> data = LocalSkin.get().policy().launcherData();
        skins = data.map(LauncherLibrary::readSkins).orElse(new LauncherLibrary.Skins(List.of(), null));
        capes = data.map(LauncherLibrary::readCapes).orElse(new LauncherLibrary.Capes(List.of(), null));
    }

    public void close() {
        for (ResourceLocation id : owned) {
            TextureLoader.release(id);
        }
        owned.clear();
        thumbs.clear();
        failed.clear();
        loaded = false;
    }

    private Optional<Path> launcherFile(String folder, String id) {
        return LocalSkin.get().policy().launcherData().map(d -> d.resolve(folder).resolve(id + ".png"));
    }

    private ResourceLocation thumb(String key, SkinPathPolicy.Kind kind, Path file, int[] budget) {
        ResourceLocation id = thumbs.get(key);
        if (id != null || failed.contains(key) || file == null) {
            return id;
        }
        if (budget[0] <= 0) {
            return null;
        }
        budget[0]--;
        Optional<ResourceLocation> loaded = LocalSkin.get().policy().resolve(file.toString(), kind)
                .flatMap(p -> TextureLoader.load(p, kind, "thumb"));
        if (loaded.isPresent()) {
            thumbs.put(key, loaded.get());
            owned.add(loaded.get());
            return loaded.get();
        }
        failed.add(key);
        return null;
    }

    private static boolean samePath(String a, Path b) {
        if (a == null || a.isBlank() || b == null) {
            return false;
        }
        try {
            return Path.of(a).toAbsolutePath().normalize().toString().toLowerCase(Locale.ROOT)
                    .equals(b.toAbsolutePath().normalize().toString().toLowerCase(Locale.ROOT));
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static boolean fileNameIs(String path, String name) {
        try {
            Path p = Path.of(path).getFileName();
            return p != null && p.toString().equalsIgnoreCase(name);
        } catch (RuntimeException e) {
            return false;
        }
    }

    private List<Item> items() {
        SkinSettings current = LocalSkin.get().settings();
        List<Item> list = new ArrayList<>();
        int[] budget = {LOADS_PER_FRAME};
        if (category == 0) {
            for (LauncherLibrary.SkinEntry e : skins.skins()) {
                Path file = launcherFile("skins", e.id()).orElse(null);
                ResourceLocation t = thumb("skin:" + e.id(), SkinPathPolicy.Kind.SKIN, file, budget);
                list.add(new Item("skin:" + e.id(), e.name(), Icon.SHIRT, samePath(current.cachedTexturePath, file),
                        () -> selectSkin(e, file), t, false, e.slim()));
            }
        } else {
            list.add(new Item("cape:none", Txt.tr("phase-core.wardrobe.no_cape"), Icon.CLOSE, !current.hasCape(),
                    () -> selectCape(""), null, true, false));
            for (String id : LauncherLibrary.BUILTIN_CAPES) {
                ResourceLocation t = ResourceLocation.fromNamespaceAndPath(PhaseCoreClient.MOD_ID, "textures/cape/" + id + ".png");
                boolean active = current.hasCape() && fileNameIs(current.capePath, id + ".png");
                list.add(new Item("cape:" + id, Txt.tr("phase-core.cape." + id), Icon.CAPE, active,
                        () -> LocalSkin.get().builtinCapePath(id).ifPresentOrElse(p -> selectCape(p.toString()),
                                () -> screen.toast(Txt.tr("phase-core.wardrobe.failed"))), t, true, false));
            }
            for (LauncherLibrary.CapeEntry e : capes.custom()) {
                Path file = launcherFile("capes", e.id()).orElse(null);
                ResourceLocation t = thumb("cape:" + e.id(), SkinPathPolicy.Kind.CAPE, file, budget);
                list.add(new Item("cape:" + e.id(), e.name(), Icon.CAPE, samePath(current.capePath, file),
                        () -> selectCape(file == null ? "" : file.toString()), t, true, false));
            }
        }
        return list;
    }

    private void selectSkin(LauncherLibrary.SkinEntry entry, Path file) {
        if (file == null || LocalSkin.get().policy().resolve(file.toString(), SkinPathPolicy.Kind.SKIN).isEmpty()) {
            screen.toast(Txt.tr("phase-core.wardrobe.failed"));
            return;
        }
        SkinSettings next = LocalSkin.get().settings();
        boolean mojang = "mojang".equals(entry.source());
        next.mode = mojang ? SkinSettings.MODE_MOJANG : SkinSettings.MODE_FILE;
        next.nick = mojang ? entry.nick() : "";
        next.cachedTexturePath = file.toString();
        next.filePath = mojang ? "" : file.toString();
        next.slim = entry.slim();
        saved(LocalSkin.get().apply(next));
    }

    private void selectCape(String path) {
        SkinSettings next = LocalSkin.get().settings();
        next.capePath = path;
        saved(LocalSkin.get().apply(next));
    }

    private void selectModel(boolean slim) {
        SkinSettings next = LocalSkin.get().settings();
        if (next.slim == slim) {
            return;
        }
        next.slim = slim;
        saved(LocalSkin.get().apply(next));
    }

    private void saved(boolean ok) {
        screen.toast(Txt.tr(ok ? "phase-core.wardrobe.saved" : "phase-core.wardrobe.failed"));
    }

    public void render(Gfx g, Ui ui, float x, float y, float w, float h, float scaleToGui) {
        ensureLoaded();
        float pad = 18;
        // left: categories
        float lx = x + pad;
        float lw = 128;
        float ly = y + 14;
        Txt.drawBold(g, Txt.tr("phase-core.wardrobe.title"), lx, ly, Txt.TITLE, Colors.BONE);
        ly += Txt.height(g, Txt.TITLE) + 12;
        String[] cats = {Txt.tr("phase-core.wardrobe.skins"), Txt.tr("phase-core.wardrobe.capes")};
        Icon[] icons = {Icon.SHIRT, Icon.CAPE};
        Anim slide = ui.anim("wardrobe#cat", () -> Anim.move(category, 420f));
        slide.set(category);
        g.round(lx, ly + slide.get() * 26, lw, 24, W.CHIP_R, 0x12EDE9E1);
        g.stroke(lx, ly + slide.get() * 26, lw, 24, W.CHIP_R, g.px(), 0x1CEDE9E1);
        for (int i = 0; i < cats.length; i++) {
            String id = "wardrobe#cat" + i;
            float hv = ui.hover(id);
            int color = i == category ? Colors.BONE : Colors.lerp(Colors.DUST, Colors.BONE, hv);
            float ry = ly + i * 26;
            Icons.draw(g, icons[i], lx + 13, ry + 12, 11f, color);
            Txt.draw(g, cats[i], lx + 24, ry + (24 - Txt.height(g, Txt.BODY)) / 2f, Txt.BODY, color);
            final int index = i;
            ui.click(id, lx, ry, lw, 24, () -> {
                if (category != index) {
                    category = index;
                    scroll = 0;
                    scrollAnim.snap(0f);
                    tabFade.snap(0f);
                    tabFade.set(1f);
                }
            });
        }
        ly += 26 * cats.length + 14;
        boolean custom = LocalSkin.get().hasCustomSkin();
        Txt.draw(g, Txt.tr("phase-core.wardrobe.model"), lx, ly, Txt.SMALL, Colors.ASH);
        ly += 10;
        g.pushAlpha(custom ? 1f : 0.45f);
        W.segmented(ui, g, "wardrobe#model", lx, ly, lw, 20, new String[]{"Classic", "Slim"},
                LocalSkin.get().slim() ? 1 : 0, i -> {
                    if (custom) {
                        selectModel(i == 1);
                    }
                });
        g.popAlpha();
        ly += 30;
        for (String line : Txt.wrap(g, Txt.tr("phase-core.wardrobe.note"), Txt.SMALL, lw, 5)) {
            Txt.draw(g, line, lx, ly, Txt.SMALL, Colors.DUST);
            ly += 8.5f;
        }

        // right: grid
        float rw = Math.max(180, Math.min(290, w * 0.36f));
        float rx = x + w - pad - rw;
        float ry = y + 12;
        float rh = h - 12 - pad;
        g.panel(rx, ry, rw, rh, W.CARD_R, Colors.withAlpha(Colors.SURFACE_1, 0.72f), Colors.LINE);
        List<Item> items = items();
        String header = cats[category];
        Txt.drawBold(g, header, rx + 12, ry + 11, Txt.BODY, Colors.BONE);
        Txt.drawRight(g, Integer.toString(category == 0 ? items.size() : items.size() - 1), rx + rw - 12, ry + 12,
                Txt.SMALL, Colors.ASH);
        float gx = rx + 10;
        float gy = ry + 28;
        float gw = rw - 20;
        float gh = rh - 38;
        if (category == 0 && items.isEmpty()) {
            g.pushAlpha(tabFade.get());
            empty(g, gx, gy, gw, gh);
            g.popAlpha();
        } else {
            g.pushAlpha(tabFade.get());
            grid(g, ui, items, gx, gy, gw, gh, scaleToGui);
            g.popAlpha();
        }

        // center: the player
        float left = lx + lw + 10;
        float right = rx - 10;
        float cx = (left + right) / 2f;
        float ph = Math.min(h * 0.74f, 250f);
        float feet = y + h - 34;
        g.glow(cx, feet + 2, ph * 0.42f, 9f, Colors.withAlpha(Colors.BONE, 0.16f));
        preview.render(g, cx, feet, ph, ui.mx, ui.my, LocalSkin.get().skinTexture(), LocalSkin.get().slim(),
                LocalSkin.get().capeTexture());
        ui.drag("wardrobe#doll", cx - ph * 0.32f, feet - ph - 6, ph * 0.64f, ph + 12, drag);
        String hint = Txt.tr("phase-core.lobby.drag_hint");
        Txt.drawCenter(g, hint, cx, feet + 10, Txt.SMALL, Colors.withAlpha(Colors.ASH, 0.6f + 0.4f * ui.hover("wardrobe#doll")));
    }

    private void empty(Gfx g, float x, float y, float w, float h) {
        float cy = y + h * 0.3f;
        Icons.draw(g, Icon.SHIRT, x + w / 2f, cy, 18f, Colors.ASH);
        cy += 18;
        String key = LocalSkin.get().policy().launcherData().isPresent() ? "phase-core.wardrobe.empty"
                : "phase-core.wardrobe.no_launcher";
        for (String line : Txt.wrap(g, Txt.tr(key), Txt.SMALL, w - 16, 4)) {
            Txt.drawCenter(g, line, x + w / 2f, cy, Txt.SMALL, Colors.DUST);
            cy += 9;
        }
    }

    private void grid(Gfx g, Ui ui, List<Item> items, float x, float y, float w, float h, float scaleToGui) {
        float gap = 6;
        float gridW = Math.max(80f, w - SCROLLBAR_GUTTER);
        int cols = Math.max(2, (int) ((gridW + gap) / (56 + gap)));
        float cw = (gridW - gap * (cols - 1)) / cols;
        float ch = cw * 1.22f;
        int rows = (items.size() + cols - 1) / cols;
        float content = rows * ch + Math.max(0, rows - 1) * gap;
        maxScroll = Math.max(0, content - h);
        scroll = Math.max(0, Math.min(maxScroll, scroll));
        scrollAnim.set(scroll);
        float sy = g.snap(scrollAnim.get());
        ui.scroll("wardrobe#grid", x, y, w, h, amount -> {
            if (maxScroll <= 0) {
                return false;
            }
            scroll = Math.max(0, Math.min(maxScroll, scroll - amount * 24));
            return true;
        });
        g.scissor(x - 2, y - 2, gridW + 4, h + 4, scaleToGui, 0, 0);
        for (int i = 0; i < items.size(); i++) {
            Item it = items.get(i);
            float ix = x + (i % cols) * (cw + gap);
            float iy = y + (i / cols) * (ch + gap) - sy;
            if (iy + ch < y || iy > y + h) {
                continue;
            }
            String id = "wardrobe#" + it.key();
            float hv = ui.hover(id);
            W.card(g, ix, iy, cw, ch, hv, it.active());
            float th = ch - 14;
            Anim zoom = ui.anim(id + "#z", () -> Anim.move(1f, 450f));
            zoom.set(1f + 0.04f * (ui.isHot(id) ? 1f : 0f));
            float z = zoom.get();
            float tcx = ix + cw / 2f;
            float tcy = iy + th / 2f + 2;
            if (it.thumb() != null) {
                g.flush();
                GuiPose.push(g.ctx());
                GuiPose.translate(g.ctx(), tcx, tcy);
                GuiPose.scale(g.ctx(), z, z);
                GuiPose.translate(g.ctx(), -tcx, -tcy);
                if (it.cape()) {
                    float s = Math.min((cw - 16) / 10f, (th - 8) / 16f);
                    g.texture(it.thumb(), tcx - 5 * s, tcy - 8 * s, 10 * s, 16 * s, 1, 1, 10, 16, 64, 32);
                } else {
                    doll(g, it.thumb(), it.slim(), ix + 6, iy + 6, cw - 12, th - 6);
                }
                g.flush();
                GuiPose.pop(g.ctx());
            } else {
                Icons.draw(g, it.icon(), tcx, tcy, 16f, it.active() ? Colors.BONE : Colors.ASH);
            }
            String name = Txt.fit(g, it.name(), Txt.SMALL, cw - 8);
            Txt.drawCenter(g, name, ix + cw / 2f, iy + ch - 10, Txt.SMALL, it.active() ? Colors.BONE : Colors.DUST);
            if (it.active()) {
                g.circle(ix + cw - 7, iy + 7, 3.2f, ThemeAccent.current());
                Icons.draw(g, Icon.CHECK, ix + cw - 7, iy + 7, 5f, Colors.ON_SUN);
            }
            ui.click(id, ix, Math.max(iy, y), cw, Math.min(iy + ch, y + h) - Math.max(iy, y), it.select());
        }
        g.endScissor();
        if (maxScroll > 0) {
            float barX = g.snap(x + gridW + (SCROLLBAR_GUTTER - SCROLLBAR_W) / 2f);
            g.round(barX, y, SCROLLBAR_W, h, SCROLLBAR_W / 2f, Colors.withAlpha(Colors.BONE, 0.04f));
            float bar = Math.max(18f, h * h / content);
            float by = y + (h - bar) * (sy / maxScroll);
            g.round(barX, by, SCROLLBAR_W, bar, SCROLLBAR_W / 2f, Colors.withAlpha(Colors.BONE, 0.38f));
        }
    }

    /** Flat front view of a skin: head, body, arms and legs with their outer layers. */
    public static void doll(Gfx g, ResourceLocation tex, boolean slim, float x, float y, float w, float h) {
        float s = Math.min(w / 16f, h / 32f);
        float ox = x + (w - 16 * s) / 2f;
        float oy = y + (h - 32 * s) / 2f;
        int aw = slim ? 3 : 4;
        part(g, tex, ox, oy, s, 8, 8, 8, 8, 4, 0);
        part(g, tex, ox, oy, s, 20, 20, 8, 12, 4, 8);
        part(g, tex, ox, oy, s, 44, 20, aw, 12, 4 - aw, 8);
        part(g, tex, ox, oy, s, 36, 52, aw, 12, 12, 8);
        part(g, tex, ox, oy, s, 4, 20, 4, 12, 4, 20);
        part(g, tex, ox, oy, s, 20, 52, 4, 12, 8, 20);
        // outer layer
        part(g, tex, ox, oy, s, 40, 8, 8, 8, 4, 0);
        part(g, tex, ox, oy, s, 20, 36, 8, 12, 4, 8);
        part(g, tex, ox, oy, s, 44, 36, aw, 12, 4 - aw, 8);
        part(g, tex, ox, oy, s, 52, 52, aw, 12, 12, 8);
        part(g, tex, ox, oy, s, 4, 36, 4, 12, 4, 20);
        part(g, tex, ox, oy, s, 4, 52, 4, 12, 8, 20);
    }

    private static void part(Gfx g, ResourceLocation tex, float ox, float oy, float s, int u, int v, int pw, int ph, int px, int py) {
        g.texture(tex, ox + px * s, oy + py * s, pw * s, ph * s, u, v, pw, ph, 64, 64);
    }
}
