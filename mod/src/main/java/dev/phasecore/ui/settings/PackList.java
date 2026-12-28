package dev.phasecore.ui.settings;

import com.mojang.blaze3d.platform.NativeImage;
import dev.phasecore.compat.GameCompat;
import dev.phasecore.ui.Ui;
import dev.phasecore.ui.W;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.render.FontTiers.Weight;
import dev.phasecore.ui.render.Gfx;
import dev.phasecore.ui.render.Icons;
import dev.phasecore.ui.render.Icons.Icon;
import dev.phasecore.ui.render.Txt;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.packs.PackSelectionModel;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.resources.IoSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Resource packs in two glass columns, Available and Selected: one click moves a pack across, arrows
 * change the order of the selected ones, the page search filters both. Changes are applied by Apply
 * (or when the settings close), with one resource reload like the vanilla screen.
 */
final class PackList implements Form.Block {
    private static final Logger LOGGER = LoggerFactory.getLogger("phase-core");
    private static final ResourceLocation UNKNOWN = ResourceLocation.withDefaultNamespace("textures/misc/unknown_pack.png");
    private static final float ROW = 34f;
    private static final float HEAD = 30f;

    private final SettingsScreen s;
    private PackSelectionModel organizer;
    private final Map<String, ResourceLocation> icons = new HashMap<>();
    private boolean dirty;

    PackList(SettingsScreen s) {
        this.s = s;
    }

    private PackSelectionModel organizer() {
        if (organizer == null) {
            Minecraft mc = Minecraft.getInstance();
            //? if >=1.21.11 {
            /*organizer = new PackSelectionModel(entry -> {
            }, this::icon, mc.getResourcePackRepository(), manager -> mc.options.updateResourcePacks(manager));
            *///?} else {
            organizer = new PackSelectionModel(() -> {
            }, this::icon, mc.getResourcePackRepository(), manager -> mc.options.updateResourcePacks(manager));
            //?}
            organizer.findNewPacks();
            dirty = false;
        }
        return organizer;
    }

    /** Applies pending changes and frees the icons; the next render starts fresh. */
    void close() {
        if (organizer != null && dirty) {
            organizer.commit();
        }
        organizer = null;
        dirty = false;
        Minecraft mc = Minecraft.getInstance();
        for (ResourceLocation id : icons.values()) {
            if (!id.equals(UNKNOWN)) {
                GameCompat.release(id);
            }
        }
        icons.clear();
    }

    private void apply() {
        if (organizer != null && dirty) {
            organizer.commit();
            dirty = false;
            s.showToast(Txt.tr("phase-core.settings.packs.applied"));
        }
    }

    private ResourceLocation icon(Pack profile) {
        return icons.computeIfAbsent(profile.getId(), id -> loadIcon(profile));
    }

    private static ResourceLocation loadIcon(Pack profile) {
        //? if >=26.1 {
        /*// one entry, with the overlays of the pack inside
        try (PackResources pack = profile.open().findFirst().orElseThrow()) {
        *///?} else {
        try (PackResources pack = profile.open()) {
        //?}
            IoSupplier<InputStream> png = pack.getRootResource("pack.png");
            if (png == null) {
                return UNKNOWN;
            }
            String safe = Util.sanitizeName(profile.getId().toLowerCase(Locale.ROOT),
                    c -> c >= 'a' && c <= 'z' || c >= '0' && c <= '9' || c == '_' || c == '-');
            ResourceLocation id = ResourceLocation.fromNamespaceAndPath("phase-core", "pack_icon/" + safe + "/" + Integer.toHexString(profile.getId().hashCode()));
            try (InputStream in = png.get()) {
                NativeImage image = NativeImage.read(in);
                GameCompat.register(id, GameCompat.texture("Phase Core pack icon", image, false));
                return id;
            }
        } catch (Exception e) {
            LOGGER.warn("Phase Core: no icon for pack {}: {}", profile.getId(), e.toString());
            return UNKNOWN;
        }
    }

    private List<PackSelectionModel.Entry> filtered(boolean enabled) {
        List<PackSelectionModel.Entry> all = (enabled ? organizer().getSelected() : organizer().getUnselected()).toList();
        String q = s.pageQuery();
        if (q.isEmpty()) {
            return all;
        }
        return SettingsSearch.filter(q, all, p -> p.getTitle().getString(), p -> description(p) + " " + p.getId());
    }

    private static String description(PackSelectionModel.Entry p) {
        String d = ChatFormatting.stripFormatting(p.getDescription().getString());
        return d == null ? "" : d.replace('\n', ' ');
    }

    // ---- header ---------------------------------------------------------------------------------

    float actions(Gfx g, Ui ui, float right, float y, float h) {
        Minecraft mc = Minecraft.getInstance();
        String apply = Txt.tr("phase-core.settings.packs.apply");
        float aw = W.labelWidth(g, apply, Icon.CHECK, Txt.BODY) + 28f;
        float x = right - aw;
        W.primary(ui, g, "packs#apply", x, y, aw, h, apply, Icon.CHECK, dirty, this::apply);
        String folder = Txt.tr("phase-core.settings.packs.folder");
        float fw = W.labelWidth(g, folder, Icon.FOLDER, Txt.BODY) + 24f;
        x -= fw + 8f;
        W.secondary(ui, g, "packs#folder", x, y, fw, h, folder, Icon.FOLDER, true,
                () -> GameCompat.openFolder(mc.getResourcePackDirectory()));
        float sw = 150f;
        x -= sw + 8f;
        s.pageSearch(g, x, y, sw);
        return x;
    }

    // ---- columns --------------------------------------------------------------------------------

    @Override
    public float height(Gfx g, float w) {
        int n = Math.max(filtered(false).size(), filtered(true).size());
        return HEAD + Math.max(1, n) * ROW + 12f + Form.SECTION_GAP + (n == 0 ? 40f : 0f);
    }

    @Override
    public void render(Gfx g, Ui ui, float x, float y, float w) {
        float gap = 14f;
        float cw = (w - gap) / 2f;
        float h = height(g, w) - Form.SECTION_GAP;
        column(g, ui, x, y, cw, h, false);
        column(g, ui, x + cw + gap, y, cw, h, true);
    }

    private void column(Gfx g, Ui ui, float x, float y, float w, float h, boolean enabled) {
        List<PackSelectionModel.Entry> packs = filtered(enabled);
        g.panel(x, y, w, h, Form.CARD_R, Colors.withAlpha(Colors.SURFACE_2, 0.85f), Colors.LINE);
        String title = Txt.tr(enabled ? "phase-core.settings.packs.selected" : "phase-core.settings.packs.available");
        Txt.draw(g, title, x + 12f, y + 11f, Txt.BODY, Colors.BONE, Weight.SEMIBOLD);
        float tw = Txt.width(g, title, Txt.BODY, Weight.SEMIBOLD);
        W.badge(g, x + 12f + tw + 6f, y + 10f, Integer.toString(packs.size()), 0x14EDE9E1, Colors.DUST);
        String note = Txt.tr(enabled ? "phase-core.settings.packs.selected_hint" : "phase-core.settings.packs.available_hint");
        Txt.drawRight(g, Txt.fit(g, note, Txt.SMALL, w * 0.5f), x + w - 12f, y + 12f, Txt.SMALL, Colors.DUST);
        g.hline(x + 10f, y + HEAD - 2f, w - 20f, Colors.LINE);
        if (packs.isEmpty()) {
            Txt.drawCenter(g, Txt.tr(enabled ? "phase-core.settings.packs.none_selected" : "phase-core.settings.packs.none_available"),
                    x + w / 2f, y + HEAD + 18f, Txt.SMALL, Colors.DUST);
            return;
        }
        float ry = y + HEAD + 4f;
        for (PackSelectionModel.Entry p : packs) {
            row(g, ui, p, x + 6f, ry, w - 12f, enabled);
            ry += ROW;
        }
    }

    private void row(Gfx g, Ui ui, PackSelectionModel.Entry p, float x, float y, float w, boolean enabled) {
        String id = "pack#" + (enabled ? "on#" : "off#") + p.getId();
        float hv = ui.hover(id);
        boolean movable = enabled ? p.canUnselect() : p.canSelect();
        g.round(x, y + 1f, w, ROW - 2f, W.CHIP_R + 1f, Colors.withAlpha(Colors.BONE, 0.05f * hv));
        float is = ROW - 10f;
        g.round(x + 5f, y + 5f, is, is, 3f, 0x14EDE9E1);
        g.texture(p.getIconTexture(), x + 5f, y + 5f, is, is, 0, 0, 64, 64, 64, 64);

        float controls = enabled ? 60f : 26f;
        float tx = x + 5f + is + 8f;
        float room = w - (tx - x) - controls;
        boolean compatible = p.getCompatibility().isCompatible();
        float nameRoom = room;
        if (!compatible) {
            String badge = Txt.tr("phase-core.settings.packs.other_version");
            float bw = Txt.width(g, badge, Txt.SMALL) + 8f;
            nameRoom -= bw + 6f;
            W.badge(g, tx + Math.min(nameRoom, Txt.width(g, Txt.fit(g, p.getTitle().getString(), Txt.BODY, nameRoom,
                    Weight.MEDIUM), Txt.BODY, Weight.MEDIUM)) + 6f, y + 6f, badge, Colors.withAlpha(Colors.CORAL, 0.18f), Colors.CORAL);
        }
        Txt.draw(g, Txt.fit(g, p.getTitle().getString(), Txt.BODY, nameRoom, Weight.MEDIUM), tx, y + 8f, Txt.BODY,
                Colors.BONE, Weight.MEDIUM);
        Txt.draw(g, Txt.fit(g, description(p), Txt.SMALL, room), tx, y + 20f, Txt.SMALL, Colors.DUST);

        float bx = x + w - 22f;
        float by = y + (ROW - 18f) / 2f;
        if (movable) {
            Icon move = enabled ? Icon.CHEVRON_LEFT : Icon.CHEVRON_RIGHT;
            W.icon(ui, g, id + "#move", bx, by, 18f, move, false, () -> toggle(p, enabled));
        } else if (enabled) {
            Icons.draw(g, Icon.CHECK, bx + 9f, by + 9f, 9f, Colors.ASH);
        }
        if (enabled) {
            if (p.canMoveDown()) {
                W.icon(ui, g, id + "#down", bx - 20f, by, 18f, Icon.CHEVRON_DOWN, false, () -> {
                    p.moveDown();
                    dirty = true;
                });
            }
            if (p.canMoveUp()) {
                W.icon(ui, g, id + "#up", bx - 40f, by, 18f, Icon.CHEVRON_UP, false, () -> {
                    p.moveUp();
                    dirty = true;
                });
            }
        }
        if (movable) {
            ui.click(id, x, y + 1f, w - controls, ROW - 2f, () -> toggle(p, enabled));
        }
    }

    private void toggle(PackSelectionModel.Entry p, boolean enabled) {
        if (enabled) {
            p.unselect();
        } else {
            p.select();
            if (!p.getCompatibility().isCompatible()) {
                s.showToast(Txt.tr("phase-core.settings.packs.incompatible"));
            }
        }
        dirty = true;
    }
}
