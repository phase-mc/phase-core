package dev.phasecore.ui.screen;

import dev.phasecore.Features;
import dev.phasecore.module.impl.StreamerModule;
import dev.phasecore.module.impl.WaypointsModule;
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
import dev.phasecore.waypoint.DeathPoint;
import dev.phasecore.waypoint.Waypoint;
import dev.phasecore.waypoint.WaypointList;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * The marked places of this world: the last death first, then the marks of the dimension the player is in, the
 * nearest first, then the rest. A click on a mark opens its name and colour; a removed one can be put back while the
 * screen is open.
 */
public final class WaypointsScreen extends FramedScreen {
    private static final float WIDTH = 440f;
    private static final float ROW = 30f;
    private static final float GAP = 3f;
    private static final float HEAD = 18f;
    /** Small text right over the blurred world, which may be a bright sky. */
    private static final int ON_WORLD = Colors.lerp(Colors.DUST, Colors.BONE, 0.6f);

    /** A line of the list: a heading (no mark, no death), the death or a mark. */
    private record Row(String heading, DeathPoint death, Waypoint mark, String place, String away) {
        float height() {
            return heading != null ? HEAD : ROW + GAP;
        }
    }

    private final List<Row> rows = new ArrayList<>();
    private final EditPopover edit = new EditPopover();
    private WaypointList built;
    private int version = -1;
    private int epoch = -1;
    private boolean hidden;
    private int first;
    private Waypoint removed;
    private int removedAt;
    private DeathPoint removedDeath;

    public WaypointsScreen(Screen parent) {
        super(Component.translatable("phase-core.waypoint.title"), parent);
    }

    private static WaypointsModule module() {
        return Features.waypoints;
    }

    // ---- rows -----------------------------------------------------------------------------------

    private void collect(LocalPlayer player) {
        WaypointList list = module().list();
        boolean hide = StreamerModule.hidesCoords();
        if (list == built && list.version() == version && epoch == Txt.epoch() && hidden == hide) {
            return;
        }
        if (list != built) {
            // another world: what was removed belongs to the old one
            removed = null;
            removedDeath = null;
        }
        built = list;
        version = list.version();
        epoch = Txt.epoch();
        hidden = hide;
        rows.clear();
        String here = WaypointsModule.dimension(player.level().dimension());
        DeathPoint d = list.death();
        if (d != null) {
            rows.add(new Row(null, d, null, place(d.x(), d.y(), d.z(), d.dimension(), here), away(player, d.x(), d.y(), d.z(), d.dimension(), here)));
        }
        List<Waypoint> near = new ArrayList<>();
        List<Waypoint> far = new ArrayList<>();
        for (Waypoint m : list.marks()) {
            (m.dimension().equals(here) ? near : far).add(m);
        }
        near.sort(Comparator.comparingInt(m -> Waypoint.distance(m.x(), m.y(), m.z(), player.getX(), player.getY(), player.getZ())));
        far.sort(Comparator.comparing(Waypoint::dimension));
        for (Waypoint m : near) {
            rows.add(new Row(null, null, m, place(m.x(), m.y(), m.z(), m.dimension(), here),
                    away(player, m.x(), m.y(), m.z(), m.dimension(), here)));
        }
        if (!far.isEmpty()) {
            rows.add(new Row(Txt.tr("phase-core.waypoint.elsewhere"), null, null, "", ""));
            for (Waypoint m : far) {
                rows.add(new Row(null, null, m, place(m.x(), m.y(), m.z(), m.dimension(), here), ""));
            }
        }
    }

    private static String place(int x, int y, int z, String dimension, String here) {
        String at = StreamerModule.hidesCoords() ? Txt.tr("phase-core.streamer.hidden") : x + "  " + y + "  " + z;
        return dimension.equals(here) ? at : dimensionName(dimension) + " · " + at;
    }

    private static String away(LocalPlayer p, int x, int y, int z, String dimension, String here) {
        return dimension.equals(here) ? Txt.tr("phase-core.hud.meters", Waypoint.distance(x, y, z, p.getX(), p.getY(), p.getZ())) : "";
    }

    private static String dimensionName(String id) {
        return switch (id) {
            case "minecraft:overworld" -> Txt.tr("phase-core.waypoint.overworld");
            case "minecraft:the_nether" -> Txt.tr("phase-core.waypoint.nether");
            case "minecraft:the_end" -> Txt.tr("phase-core.waypoint.end");
            // a dimension of a mod or a server has no translated name
            default -> id.substring(id.indexOf(':') + 1).replace('_', ' ');
        };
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
        String add = Txt.tr("phase-core.waypoint.add");
        float aw = W.labelWidth(g, add, Icon.PIN, Txt.BODY) + 24f;
        boolean room = built.marks().size() < WaypointList.MAX;
        W.primary(ui, g, "wp#add", cx + cw - aw, cy, aw, W.BUTTON_H, add, Icon.PIN, room, () -> module().place(minecraft));
        float right = cx + cw - aw - 6f;
        if (removed != null || removedDeath != null) {
            String undo = Txt.tr("phase-core.waypoint.undo");
            float bw = W.labelWidth(g, undo, Icon.UNDO, Txt.BODY) + 18f;
            W.ghost(ui, g, "wp#undo", right - bw, cy, bw, W.BUTTON_H, undo, Icon.UNDO, false, this::putBack);
            right -= bw + 6f;
        }
        String hint = Txt.tr("phase-core.waypoint.hint", module().key().getTranslatedKeyMessage().getString());
        List<String> lines = Txt.wrap(g, hint, Txt.SMALL, right - cx, 2);
        float ly = cy + (W.BUTTON_H - lines.size() * 9f) / 2f + 1f;
        for (String line : lines) {
            Txt.draw(g, line, cx, ly, Txt.SMALL, ON_WORLD, Weight.MEDIUM);
            ly += 9f;
        }
        cy += W.BUTTON_H + 10f;
        if (rows.isEmpty()) {
            empty(g, cx, cy, cw, y + h - cy);
            return;
        }
        list(g, cx, cy, cw, y + h - cy - 10f);
    }

    private static void empty(Gfx g, float x, float y, float w, float h) {
        float cy = y + Math.min(h, 170f) / 2f;
        Icons.draw(g, Icon.PIN, x + w / 2f, cy - 18f, 22f, Colors.ASH);
        Txt.drawCenter(g, Txt.tr("phase-core.waypoint.empty"), x + w / 2f, cy, Txt.BODY, Colors.BONE);
        Txt.drawCenter(g, Txt.tr("phase-core.waypoint.empty_hint"), x + w / 2f, cy + 13f, Txt.SMALL, ON_WORLD);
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
        ui.scroll("wp#list", x, y, w, h, amount -> {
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
        Waypoint m = r.mark;
        String id = m == null ? "wp#death" : "wp#" + index;
        boolean dim = m != null && !m.visible();
        float hv = m == null ? 0f : ui.hover(id);
        W.card(g, x, y, w, ROW, hv, false);
        if (m != null) {
            // under the buttons of the row
            ui.click(id, x, y, w, ROW, () -> edit.open(m));
        }
        float cy = y + ROW / 2f;
        int color = m == null ? Colors.DANGER : m.color();
        g.pushAlpha(dim ? 0.45f : 1f);
        g.moonPhase(x + 14f, cy, 4.5f, 0.62f, false, color, Colors.withAlpha(color, 0.3f));
        float right = x + w - 8f;
        g.popAlpha();
        W.close(ui, g, id + "del", right - 16f, cy - 8f, 16f, Icon.CLOSE, () -> remove(r));
        right -= 20f;
        if (m != null) {
            W.toggle(ui, g, id + "show", right - W.SWITCH_W - 2f, cy - W.SWITCH_H / 2f, m.visible(), () -> {
                if (module().list().replace(m, m.withVisible(!m.visible()))) {
                    module().save();
                }
            });
            right -= W.SWITCH_W + 10f;
        }
        g.pushAlpha(dim ? 0.55f : 1f);
        if (!r.away.isEmpty()) {
            Txt.drawRight(g, r.away, right, cy - Txt.height(g, Txt.BODY) / 2f, Txt.BODY, Colors.DUST);
            right -= Txt.width(g, r.away, Txt.BODY) + 8f;
        }
        float tx = x + 27f;
        String name = m == null ? Txt.tr("phase-core.waypoint.death") : m.name();
        Txt.draw(g, Txt.fit(g, name, Txt.BODY, right - tx, Weight.MEDIUM), tx, y + 6f, Txt.BODY, Colors.BONE, Weight.MEDIUM);
        String under = m == null && r.death.time() > 0 ? r.place + " · " + QuickPlay.ago(r.death.time()) : r.place;
        Txt.draw(g, Txt.fit(g, under, Txt.SMALL, right - tx), tx, y + 17f, Txt.SMALL, Colors.DUST);
        g.popAlpha();
    }

    // ---- actions --------------------------------------------------------------------------------

    private void remove(Row r) {
        WaypointList list = module().list();
        if (r.mark == null) {
            removedDeath = r.death;
            removed = null;
            list.setDeath(null);
        } else {
            int at = list.remove(r.mark);
            if (at < 0) {
                return;
            }
            removed = r.mark;
            removedAt = at;
            removedDeath = null;
        }
        module().save();
    }

    private void putBack() {
        WaypointList list = module().list();
        if (removedDeath != null) {
            if (list.death() == null) {
                list.setDeath(removedDeath);
            }
        } else if (removed != null && !list.insert(removedAt, removed)) {
            toast(Txt.tr("phase-core.waypoint.full"));
            return;
        }
        removed = null;
        removedDeath = null;
        module().save();
    }

    @Override
    protected boolean onKey(int keyCode, int scanCode, int modifiers) {
        if (popoverOpen(edit)) {
            return edit.key(keyCode, modifiers);
        }
        if (keyCode == GLFW.GLFW_KEY_Z && (modifiers & GLFW.GLFW_MOD_CONTROL) != 0 && (removed != null || removedDeath != null)) {
            putBack();
            return true;
        }
        return false;
    }

    @Override
    protected boolean onChar(char chr) {
        return popoverOpen(edit) && edit.type(chr);
    }

    /** The name and the colour of one mark; nothing changes until «Save». */
    private final class EditPopover implements Popover {
        private static final float W_ = 236f;
        private static final float FIELD = 23f;
        private Waypoint mark;
        private String text = "";
        private int color;

        void open(Waypoint m) {
            mark = m;
            text = m.name();
            color = m.color();
            openPopover(this);
        }

        @Override
        public float[] bounds(float screenW, float screenH) {
            float h = 12f + 12f + FIELD + 10f + 14f + 10f + W.BUTTON_H + 12f;
            return new float[]{(screenW - W_) / 2f, (screenH - h) / 2f, W_, h};
        }

        @Override
        public void render(Gfx g, Ui ui, float x, float y, float w, float h) {
            W.popover(g, x, y, w, h);
            float cx = x + 12f;
            float cw = w - 24f;
            float cy = y + 12f;
            Txt.draw(g, Txt.tr("phase-core.waypoint.name"), cx, cy, Txt.SMALL, Colors.ASH);
            cy += 12f;
            g.round(cx, cy, cw, FIELD, 5f, Colors.withAlpha(Colors.BONE, 0.05f));
            g.stroke(cx, cy, cw, FIELD, 5f, g.px(), Colors.withAlpha(ThemeAccent.current(), 0.6f));
            float ty = cy + (FIELD - Txt.height(g, Txt.BODY)) / 2f;
            String shown = text;
            while (!shown.isEmpty() && Txt.width(g, shown, Txt.BODY) > cw - 20f) {
                shown = shown.substring(shown.offsetByCodePoints(0, 1));
            }
            Txt.draw(g, shown, cx + 8f, ty, Txt.BODY, Colors.BONE);
            if (Motion.reduced() || Motion.millis() % 1000 < 560) {
                g.rect(cx + 9f + Txt.width(g, shown, Txt.BODY), ty - 1f, g.px() * 1.5f, Txt.height(g, Txt.BODY) + 2f, Colors.BONE);
            }
            cy += FIELD + 10f;
            int[] palette = Waypoint.palette();
            for (int i = 0; i < palette.length; i++) {
                float sx = cx + 6f + i * 17f;
                String id = "wp#color" + i;
                int c = palette[i];
                if (c == color) {
                    g.ring(sx, cy + 7f, 7f, g.px() * 1.5f, Colors.BONE);
                }
                g.circle(sx, cy + 7f, 4.6f + 0.5f * ui.hover(id), c);
                ui.click(id, sx - 8f, cy - 1f, 16f, 16f, () -> color = c);
            }
            cy += 14f + 10f;
            float bw = (cw - 6f) / 2f;
            W.primary(ui, g, "wp#save", cx, cy, bw, W.BUTTON_H, Txt.tr("phase-core.configs.save"), null,
                    Waypoint.cleanName(text) != null, this::commit);
            W.secondary(ui, g, "wp#cancel", cx + bw + 6f, cy, bw, W.BUTTON_H, Txt.tr("phase-core.configs.cancel"), null, true,
                    WaypointsScreen.this::closePopover);
        }

        private void commit() {
            String name = Waypoint.cleanName(text);
            if (name == null) {
                return;
            }
            if (module().list().replace(mark, mark.withName(name).withColor(color))) {
                module().save();
            }
            closePopover();
        }

        boolean key(int keyCode, int modifiers) {
            boolean ctrl = (modifiers & GLFW.GLFW_MOD_CONTROL) != 0;
            switch (keyCode) {
                case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> commit();
                case GLFW.GLFW_KEY_BACKSPACE -> text = ctrl || text.isEmpty() ? ""
                        : text.substring(0, text.offsetByCodePoints(text.length(), -1));
                case GLFW.GLFW_KEY_V -> {
                    String clip = ctrl ? minecraft.keyboardHandler.getClipboard() : null;
                    for (int i = 0; clip != null && i < clip.length(); i++) {
                        type(clip.charAt(i));
                    }
                }
                default -> {
                }
            }
            // the field keeps every key while it is open
            return true;
        }

        boolean type(char chr) {
            int n = text.codePointCount(0, text.length());
            boolean pair = Character.isLowSurrogate(chr) && !text.isEmpty() && Character.isHighSurrogate(text.charAt(text.length() - 1));
            if (!Character.isISOControl(chr) && chr != '§' && (n < Waypoint.MAX_NAME || pair)) {
                text = text + chr;
            }
            return true;
        }
    }
}
