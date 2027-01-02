package dev.phasecore.visual;

import dev.phasecore.Features;
import dev.phasecore.compat.WorldView;
import dev.phasecore.module.impl.WaypointsModule;
import dev.phasecore.storage.Storage;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.core.ThemeAccent;
import dev.phasecore.ui.render.FontTiers.Weight;
import dev.phasecore.ui.render.Gfx;
import dev.phasecore.ui.render.Txt;
import dev.phasecore.waypoint.DeathPoint;
import dev.phasecore.waypoint.ScreenPoint;
import dev.phasecore.waypoint.Waypoint;
import dev.phasecore.waypoint.WaypointList;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * The marked places over the world: a small moon in the colour of the mark, its name and the distance. Drawn on the
 * HUD, so the text stays sharp and shader packs do not touch it. The place of death also points from the edge of the
 * screen while it is out of view, and so does the chest the player is led to. Strings are rebuilt only when a whole metre changes.
 */
public final class WaypointMarks {
    /** Closer than this the mark fades, so it does not cover the place itself. */
    private static final float FADE_FROM = 6f;
    private static final float FADE_TO = 1.5f;
    /** The crosshair counts as aimed within this many GUI pixels. */
    private static final float AIM = 22f;
    private static final float NAME = 0.9f;
    private static final float META = 0.8f;
    private static final float DOT = 3f;
    /** The mark hangs a little over the block. */
    private static final double LIFT = 1.3;

    private static final class Label {
        /** The middle of the block, the height of its floor. */
        final double x, y, z;
        final String name;
        final int color;
        final boolean death;
        final boolean chest;
        int metres = -1;
        String away = "";

        Label(double x, double y, double z, String name, int color, boolean death, boolean chest) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.name = name;
            this.color = color;
            this.death = death;
            this.chest = chest;
        }
    }

    private static final Comparator<Label> FAR_FIRST = (a, b) -> Integer.compare(b.metres, a.metres);
    private static final List<Label> LABELS = new ArrayList<>();
    private static final ScreenPoint POINT = new ScreenPoint();
    private static WaypointList list;
    private static int version = -1;
    private static int epoch = -1;
    private static Object dimension;
    private static DeathPoint death;
    private static Storage goal;
    private static boolean marksOn;

    private WaypointMarks() {
    }

    public static void render(GuiGraphics context, Minecraft client) {
        LocalPlayer player = client.player;
        if (player == null || client.level == null) {
            return;
        }
        WaypointsModule module = Features.waypoints;
        collect(module, client);
        if (LABELS.isEmpty()) {
            return;
        }
        Vec3 at = player.position();
        for (int i = 0; i < LABELS.size(); i++) {
            Label l = LABELS.get(i);
            double dx = l.x - at.x;
            double dy = l.y - at.y;
            double dz = l.z - at.z;
            int metres = (int) Math.round(Math.sqrt(dx * dx + dy * dy + dz * dz));
            if (metres != l.metres) {
                l.metres = metres;
                l.away = Txt.tr("phase-core.hud.meters", metres);
            }
        }
        // the nearest one last, on top
        LABELS.sort(FAR_FIRST);
        float w = context.guiWidth();
        float h = context.guiHeight();
        WorldView.refresh(client);
        Gfx g = Gfx.begin(context, (float) client.getWindow().getGuiScale());
        Txt.beginHud(g.pxPerUnit());
        float s = module.size();
        for (int i = 0; i < LABELS.size(); i++) {
            Label l = LABELS.get(i);
            WorldView.project(l.x, l.y + (l.chest ? 0.5 : LIFT), l.z, w, h, POINT);
            if (POINT.inside(w, h, 0f)) {
                float dx = POINT.x - w / 2f;
                float dy = POINT.y - h / 2f;
                boolean aimed = dx * dx + dy * dy < AIM * AIM * s * s;
                mark(g, l, g.snap(POINT.x), g.snap(POINT.y), s, aimed, module.namesAlways());
            } else if (player.isAlive() && (l.death && module.showsArrow() || l.chest && Features.chests.showsArrow())) {
                pointer(g, l, w, h, s);
            }
        }
        Txt.endHud();
        g.flush();
    }

    private static void collect(WaypointsModule module, Minecraft client) {
        WaypointList now = module.list();
        boolean on = Features.on(module);
        DeathPoint shown = on ? module.shownDeath() : null;
        Storage to = Features.chests.goal();
        Object here = client.level.dimension();
        if (now == list && now.version() == version && epoch == Txt.epoch() && here == dimension && shown == death
                && to == goal && on == marksOn) {
            return;
        }
        list = now;
        version = now.version();
        epoch = Txt.epoch();
        dimension = here;
        death = shown;
        goal = to;
        marksOn = on;
        LABELS.clear();
        String id = WaypointsModule.dimension(client.level.dimension());
        for (Waypoint m : now.marks()) {
            if (on && m.visible() && m.dimension().equals(id)) {
                LABELS.add(new Label(m.x() + 0.5, m.y(), m.z() + 0.5, m.name(), m.color(), false, false));
            }
        }
        if (shown != null && shown.dimension().equals(id)) {
            LABELS.add(new Label(shown.x() + 0.5, shown.y(), shown.z() + 0.5, Txt.tr("phase-core.waypoint.death"), Colors.DANGER,
                    true, false));
        }
        if (to != null && to.dimension().equals(id)) {
            LABELS.add(new Label(to.centerX(), to.at().y(), to.centerZ(), Features.chests.title(to), ThemeAccent.current(), false, true));
        }
    }

    private static void mark(Gfx g, Label l, float x, float y, float s, boolean aimed, boolean named) {
        // a chest among others has to be told apart at arm's length too
        float near = l.chest ? 1f : Math.max(0f, Math.min(1f, (l.metres - FADE_TO) / (FADE_FROM - FADE_TO)));
        if (near <= 0.01f) {
            return;
        }
        g.pushAlpha(near * (aimed || l.death || l.chest ? 1f : 0.88f));
        float r = DOT * s * (aimed ? 1.2f : 1f);
        g.circle(x, y, r + 1.2f, Colors.withAlpha(Colors.NIGHT, 0.55f));
        g.moonPhase(x, y, r, 0.62f, false, l.color, Colors.withAlpha(l.color, 0.34f));
        if (l.chest && l.metres < FADE_FROM) {
            g.popAlpha();
            return;
        }
        boolean name = named || aimed || l.death || l.chest;
        float nameSize = NAME * s;
        float metaSize = META * s;
        float nw = name ? Txt.width(g, l.name, nameSize, Weight.MEDIUM) : 0f;
        float mw = Txt.width(g, l.away, metaSize, Weight.MEDIUM);
        float gap = name ? 4f * s : 0f;
        float tw = nw + gap + mw;
        float ch = 11f * s;
        float cx = g.snap(x - tw / 2f - 4f * s);
        float cy = g.snap(y + r + 3.5f * s);
        g.round(cx, cy, tw + 8f * s, ch, 3f * s, Colors.withAlpha(Colors.NIGHT, aimed ? 0.8f : 0.7f));
        float tx = cx + 4f * s;
        if (name) {
            Txt.draw(g, l.name, tx, cy + (ch - Txt.height(g, nameSize)) / 2f, nameSize, l.death ? Colors.DANGER_TEXT : Colors.BONE,
                    Weight.MEDIUM);
        }
        Txt.draw(g, l.away, tx + nw + gap, cy + (ch - Txt.height(g, metaSize)) / 2f, metaSize, Colors.lerp(Colors.DUST, Colors.BONE, 0.7f),
                Weight.MEDIUM);
        g.popAlpha();
    }

    /** An arrow at the edge of the screen towards the place of death or the chest. */
    private static void pointer(Gfx g, Label l, float w, float h, float s) {
        // clear of the hotbar and the bars below, and of the notices above
        POINT.toEdge(20f, 34f, w - 20f, h - 62f, w / 2f, h / 2f);
        float x = POINT.x;
        float y = POINT.y;
        float dx = POINT.dirX;
        float dy = POINT.dirY;
        float r = 6.5f * s;
        g.circle(x, y, r, Colors.withAlpha(Colors.NIGHT, 0.6f));
        float tip = 4f * s;
        float back = 2.4f * s;
        float side = 3f * s;
        X[0] = x + dx * tip;
        Y[0] = y + dy * tip;
        X[1] = x - dx * back - dy * side;
        Y[1] = y - dy * back + dx * side;
        X[2] = x - dx * back + dy * side;
        Y[2] = y - dy * back - dx * side;
        g.polygon(X, Y, 3, l.color);
        float size = META * s;
        float tw = Txt.width(g, l.away, size, Weight.MEDIUM);
        // the number stays between the arrow and the middle of the screen
        float cw = tw + 8f * s;
        float ch = 11f * s;
        float cx = g.snap(x - dx * (r + 3f * s + cw / 2f) - cw / 2f);
        float cy = g.snap(y - dy * (r + 3f * s + ch / 2f) - ch / 2f);
        g.round(cx, cy, cw, ch, 3f * s, Colors.withAlpha(Colors.NIGHT, 0.7f));
        Txt.draw(g, l.away, cx + 4f * s, cy + (ch - Txt.height(g, size)) / 2f, size, l.death ? Colors.DANGER_TEXT : Colors.BONE, Weight.MEDIUM);
    }

    private static final float[] X = new float[3];
    private static final float[] Y = new float[3];
}
