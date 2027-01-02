package dev.phasecore.ui.screen;

import dev.phasecore.Features;
import dev.phasecore.compat.GuiPose;
import dev.phasecore.module.impl.ChestMemoryModule;
import dev.phasecore.module.impl.StreamerModule;
import dev.phasecore.module.impl.WaypointsModule;
import dev.phasecore.search.SearchText;
import dev.phasecore.storage.Storage;
import dev.phasecore.storage.StorageList;
import dev.phasecore.storage.StoredItem;
import dev.phasecore.ui.W;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.render.FontTiers.Weight;
import dev.phasecore.ui.render.Gfx;
import dev.phasecore.ui.render.Icons;
import dev.phasecore.ui.render.Icons.Icon;
import dev.phasecore.ui.render.Txt;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Where a thing lies: the remembered chests that hold what is typed, the nearest first, or all of them without a
 * query. A click leads to the chest. What lies there now may differ, so every line tells when the chest was seen.
 */
public final class ChestsScreen extends FramedScreen {
    private static final float WIDTH = 440f;
    private static final float ROW = 30f;
    private static final float GAP = 3f;
    private static final float HEAD = 18f;
    /** Small text right over the blurred world, which may be a bright sky. */
    private static final int ON_WORLD = Colors.lerp(Colors.DUST, Colors.BONE, 0.6f);
    /** Names of things in the line of a chest; the rest would not fit anyway. */
    private static final int SUMMARY = 6;

    private record Row(String heading, Storage chest, ItemStack icon, String name, String under, String away) {
        float height() {
            return heading != null ? HEAD : ROW + GAP;
        }
    }

    private final List<Row> rows = new ArrayList<>();
    private String query;
    private Object built;
    private int first;
    private Storage forgotten;
    private StorageList forgottenIn;

    public ChestsScreen(Screen parent, String query) {
        super(Component.translatable("phase-core.chests.title"), parent);
        this.query = query;
    }

    private static ChestMemoryModule module() {
        return Features.chests;
    }

    // ---- rows -----------------------------------------------------------------------------------

    private record Key(String query, int list, int version, int epoch, boolean hidden, BlockPos at) {
    }

    private void collect(LocalPlayer player) {
        StorageList list = module().list();
        Key now = new Key(query, System.identityHashCode(list), list.version(), Txt.epoch(), StreamerModule.hidesCoords(),
                player.blockPosition());
        if (now.equals(built)) {
            return;
        }
        built = now;
        rows.clear();
        String here = WaypointsModule.dimension(player.level().dimension());
        List<StorageList.Hit> hits;
        if (SearchText.of(query).isEmpty()) {
            hits = list.all().stream().filter(s -> !s.items().isEmpty() && module().there(s))
                    .map(s -> new StorageList.Hit(s, List.of())).toList();
        } else {
            hits = module().find(query);
        }
        List<StorageList.Hit> near = new ArrayList<>();
        List<StorageList.Hit> far = new ArrayList<>();
        for (StorageList.Hit hit : hits) {
            (hit.storage().ender() || hit.storage().dimension().equals(here) ? near : far).add(hit);
        }
        // an ender chest may stand anywhere, so it has no distance and goes first
        near.sort(Comparator.comparingDouble(h -> h.storage().ender() ? -1 : distance(player, h.storage())));
        far.sort(Comparator.comparing((StorageList.Hit h) -> h.storage().dimension())
                .thenComparingLong(h -> -h.storage().seen()));
        for (StorageList.Hit hit : near) {
            Storage s = hit.storage();
            rows.add(row(hit, here, s.ender() ? "" : Txt.tr("phase-core.hud.meters", Math.round(distance(player, s)))));
        }
        if (!far.isEmpty()) {
            rows.add(new Row(Txt.tr("phase-core.waypoint.elsewhere"), null, ItemStack.EMPTY, "", "", ""));
            for (StorageList.Hit hit : far) {
                rows.add(row(hit, here, ""));
            }
        }
    }

    private static double distance(LocalPlayer p, Storage s) {
        double dx = s.centerX() - p.getX();
        double dy = s.centerY() - p.getY();
        double dz = s.centerZ() - p.getZ();
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    private static String nameOf(StoredItem item) {
        return item.name() != null ? item.name() : module().itemName(item.id());
    }

    private static Row row(StorageList.Hit hit, String here, String away) {
        Storage s = hit.storage();
        List<String> under = new ArrayList<>();
        String name;
        ItemStack icon;
        if (hit.items().isEmpty()) {
            name = module().title(s);
            icon = module().icon(s.block());
            under.add(place(s, here));
            under.add(QuickPlay.ago(s.seen()));
            Set<String> names = new LinkedHashSet<>();
            for (StoredItem item : s.items()) {
                names.add(nameOf(item));
                if (names.size() >= SUMMARY) {
                    break;
                }
            }
            under.add(String.join(", ", names));
        } else {
            StoredItem best = hit.items().get(0);
            name = nameOf(best) + " ×" + hit.count();
            icon = module().icon(best.id());
            under.add(module().title(s));
            if (hit.box() != null) {
                under.add(Txt.tr(hit.spread() ? "phase-core.chests.partly" : "phase-core.chests.inside", hit.box()));
            }
            under.add(place(s, here));
            under.add(QuickPlay.ago(s.seen()));
        }
        under.removeIf(String::isEmpty);
        return new Row(null, s, icon, name, String.join(" · ", under), away);
    }

    private static String place(Storage s, String here) {
        if (s.ender()) {
            return "";
        }
        String at = StreamerModule.hidesCoords() ? Txt.tr("phase-core.streamer.hidden")
                : s.at().x() + "  " + s.at().y() + "  " + s.at().z();
        return s.dimension().equals(here) ? at : WaypointsScreen.dimensionName(s.dimension()) + " · " + at;
    }

    // ---- drawing --------------------------------------------------------------------------------

    @Override
    protected void body(Gfx g, float x, float y, float w, float h) {
        LocalPlayer player = minecraft.player;
        if (player == null) {
            return;
        }
        collect(player);
        float cw = Math.min(w - 32f, WIDTH);
        float cx = x + (w - cw) / 2f;
        float cy = y + 6f;
        float right = cx + cw;
        if (forgotten != null && forgottenIn == module().list()) {
            String undo = Txt.tr("phase-core.waypoint.undo");
            float bw = W.labelWidth(g, undo, Icon.UNDO, Txt.BODY) + 18f;
            W.ghost(ui, g, "cm#undo", right - bw, cy, bw, W.BUTTON_H, undo, Icon.UNDO, false, this::putBack);
            right -= bw + 6f;
        }
        if (module().goal() != null) {
            String stop = Txt.tr("phase-core.chests.stop");
            float bw = W.labelWidth(g, stop, Icon.PIN, Txt.BODY) + 18f;
            W.ghost(ui, g, "cm#stop", right - bw, cy, bw, W.BUTTON_H, stop, Icon.PIN, false, () -> module().lead(null, ""));
            right -= bw + 6f;
        }
        // the world behind may be a bright sky
        g.round(cx, cy, right - cx, W.BUTTON_H, 5f, Colors.withAlpha(Colors.NIGHT, 0.62f));
        SearchField.draw(g, cx, cy, right - cx, W.BUTTON_H, query, Txt.tr("phase-core.chests.field"));
        cy += W.BUTTON_H + 7f;
        String hint = Txt.tr(rows.isEmpty() ? "phase-core.chests.seen_only" : "phase-core.chests.hint");
        Txt.draw(g, Txt.fit(g, hint, Txt.SMALL, cw, Weight.MEDIUM), cx + 2f, cy, Txt.SMALL, ON_WORLD, Weight.MEDIUM);
        cy += 15f;
        if (rows.isEmpty()) {
            empty(g, cx, cy, cw, y + h - cy);
            return;
        }
        list(g, cx, cy, cw, y + h - cy - 10f);
    }

    private void empty(Gfx g, float x, float y, float w, float h) {
        boolean nothing = module().list().isEmpty();
        float cy = y + Math.min(h, 170f) / 2f;
        Icons.draw(g, nothing ? Icon.CUBE : Icon.SEARCH, x + w / 2f, cy - 18f, 22f, Colors.ASH);
        Txt.drawCenter(g, Txt.tr(nothing ? "phase-core.chests.empty" : "phase-core.chests.none"), x + w / 2f, cy, Txt.BODY, Colors.BONE);
        Txt.drawCenter(g, Txt.tr(nothing ? "phase-core.chests.empty_hint" : "phase-core.chests.none_hint"), x + w / 2f, cy + 13f,
                Txt.SMALL, ON_WORLD);
    }

    /** Scrolled by whole rows, so nothing is ever cut in half. */
    private void list(Gfx g, float x, float y, float w, float h) {
        int maxFirst = 0;
        float tail = 0f;
        for (int i = rows.size() - 1; i >= 0; i--) {
            tail += rows.get(i).height();
            if (tail > h) {
                maxFirst = i + 1;
                break;
            }
        }
        int last = maxFirst;
        first = Math.max(0, Math.min(first, last));
        ui.scroll("cm#list", x, y, w, h, amount -> {
            first = Math.max(0, Math.min(last, first - (int) Math.signum(amount)));
            return true;
        });
        float ry = y;
        int shown = 0;
        for (int i = first; i < rows.size(); i++) {
            Row r = rows.get(i);
            if (ry + r.height() > y + h + GAP) {
                break;
            }
            if (r.heading != null) {
                Txt.draw(g, r.heading, x + 2f, ry + HEAD - 5f - Txt.height(g, Txt.SMALL), Txt.SMALL, ON_WORLD, Weight.MEDIUM);
            } else {
                row(g, r, i, x, ry, w);
            }
            ry += r.height();
            shown++;
        }
        if (last > 0) {
            float track = ry - y - GAP;
            float thumb = Math.max(14f, track * shown / rows.size());
            float at = (float) first / last;
            g.round(x + w + 5f, y, 2f, track, 1f, Colors.withAlpha(Colors.BONE, 0.06f));
            g.round(x + w + 5f, y + (track - thumb) * at, 2f, thumb, 1f, Colors.withAlpha(Colors.BONE, 0.22f));
        }
    }

    private void row(Gfx g, Row r, int index, float x, float y, float w) {
        String id = "cm#" + index;
        boolean leads = !r.chest.ender();
        W.card(g, x, y, w, ROW, leads ? ui.hover(id) : 0f, r.chest.equals(module().goal()));
        if (leads) {
            // under the button of the row
            ui.click(id, x, y, w, ROW, () -> lead(r.chest));
        }
        float cy = y + ROW / 2f;
        if (r.icon.isEmpty()) {
            Icons.draw(g, Icon.CUBE, x + 16f, cy, 12f, Colors.ASH);
        } else {
            g.beforeOther();
            GuiPose.push(g.ctx());
            GuiPose.translate(g.ctx(), x + 8f, cy - 8f);
            g.ctx().renderItem(r.icon, 0, 0);
            GuiPose.pop(g.ctx());
            g.flush();
        }
        float right = x + w - 8f;
        W.close(ui, g, id + "del", right - 16f, cy - 8f, 16f, Icon.CLOSE, () -> forget(r.chest));
        right -= 22f;
        if (!r.away.isEmpty()) {
            Txt.drawRight(g, r.away, right, cy - Txt.height(g, Txt.BODY) / 2f, Txt.BODY, Colors.DUST);
            right -= Txt.width(g, r.away, Txt.BODY) + 8f;
        }
        float tx = x + 32f;
        Txt.draw(g, Txt.fit(g, r.name, Txt.BODY, right - tx, Weight.MEDIUM), tx, y + 6f, Txt.BODY, Colors.BONE, Weight.MEDIUM);
        Txt.draw(g, Txt.fit(g, r.under, Txt.SMALL, right - tx), tx, y + 17f, Txt.SMALL, Colors.DUST);
    }

    // ---- actions --------------------------------------------------------------------------------

    private void lead(Storage chest) {
        module().lead(chest, query);
        // back to the world, not to the Pult the list may have been opened from
        minecraft.setScreen(null);
    }

    private void forget(Storage chest) {
        forgotten = chest;
        forgottenIn = module().list();
        module().forget(List.of(chest));
    }

    private void putBack() {
        if (forgotten != null && forgottenIn == module().list()) {
            module().restore(List.of(forgotten));
        }
        forgotten = null;
        forgottenIn = null;
    }

    private void search(String text) {
        query = text;
        first = 0;
    }

    @Override
    protected boolean onKey(int keyCode, int scanCode, int modifiers) {
        boolean ctrl = (modifiers & GLFW.GLFW_MOD_CONTROL) != 0;
        switch (keyCode) {
            case GLFW.GLFW_KEY_BACKSPACE -> search(SearchField.erase(query, ctrl));
            case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> {
                // the nearest one that can be led to
                for (Row r : rows) {
                    if (!query.isBlank() && r.chest != null && !r.chest.ender()) {
                        lead(r.chest);
                        break;
                    }
                }
            }
            case GLFW.GLFW_KEY_Z -> {
                if (!ctrl || forgotten == null) {
                    return false;
                }
                putBack();
            }
            case GLFW.GLFW_KEY_V -> {
                if (!ctrl) {
                    return false;
                }
                String clip = minecraft.keyboardHandler.getClipboard();
                for (int i = 0; i < clip.length() && query.length() < SearchText.MAX_LENGTH; i++) {
                    onChar(clip.charAt(i));
                }
            }
            default -> {
                return false;
            }
        }
        return true;
    }

    @Override
    protected boolean onChar(char chr) {
        if (Character.isISOControl(chr) || chr == '§' || query.isEmpty() && Character.isWhitespace(chr)
                || query.length() >= SearchText.MAX_LENGTH) {
            return false;
        }
        search(query + chr);
        return true;
    }
}
