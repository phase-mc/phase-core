package dev.phasecore.module.impl;

import dev.phasecore.compat.GameCompat;
import dev.phasecore.compat.ServerState;
import dev.phasecore.hud.Notices;
import dev.phasecore.lan.LanGuest;
import dev.phasecore.module.ActionKeyModule;
import dev.phasecore.module.Editable;
import dev.phasecore.module.ModuleCategory;
import dev.phasecore.module.ModuleIds;
import dev.phasecore.module.setting.BoolSetting;
import dev.phasecore.module.setting.ChoiceSetting;
import dev.phasecore.module.setting.FloatSetting;
import dev.phasecore.ui.core.Motion;
import dev.phasecore.ui.render.Txt;
import dev.phasecore.ui.screen.WaypointsScreen;
import dev.phasecore.waypoint.DeathPoint;
import dev.phasecore.waypoint.DeathWatch;
import dev.phasecore.waypoint.DeathWatch.Spot;
import dev.phasecore.waypoint.Waypoint;
import dev.phasecore.waypoint.WaypointList;
import dev.phasecore.waypoint.WaypointStore;
import dev.phasecore.waypoint.WorldKey;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.resources.ResourceKey;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Path;

/**
 * Places the player marked and the place of the last death, shown over the world. A tap of the key marks the place
 * the player stands on, a longer press opens the list. Everything stays on this computer.
 */
public final class WaypointsModule extends ActionKeyModule implements Editable {
    /** A press longer than this opens the list. */
    private static final double HOLD_MS = 350;
    private static final Logger LOGGER = LoggerFactory.getLogger("phase-core");

    private final ChoiceSetting names = add(new ChoiceSetting("wp_names", "always", "always", "aim"));
    private final FloatSetting size = add(new FloatSetting("wp_size", 1f, 0.75f, 1.5f, 0.05f, FloatSetting.Format.MULTIPLIER));
    private final BoolSetting death = add(new BoolSetting("wp_death", true));
    private final BoolSetting arrow = add(new BoolSetting("wp_arrow", true));

    private final WaypointStore store;
    private final DeathWatch watch = new DeathWatch();
    private ClientPacketListener session;
    /** When the key went down; negative while it is up or has already done its work. */
    private double pressedAt = -1;

    public WaypointsModule(KeyMapping key, Path servers) {
        super(ModuleIds.WAYPOINTS, ModuleCategory.WORLD, true, key);
        store = new WaypointStore(servers);
        arrow.visibleWhen(death::on);
    }

    public WaypointList list() {
        return store.list();
    }

    public boolean namesAlways() {
        return names.is("always");
    }

    public float size() {
        return size.value();
    }

    /** The last death, when it is to be shown. */
    public DeathPoint shownDeath() {
        return death.on() ? store.list().death() : null;
    }

    public boolean showsArrow() {
        return arrow.on();
    }

    // ---- the world being played -----------------------------------------------------------------

    public void tick(Minecraft client) {
        LocalPlayer player = client.player;
        ClientPacketListener now = player == null ? null : client.getConnection();
        if (now != session) {
            session = now;
            watch.reset();
            if (now == null) {
                store.close();
            } else {
                open(client, now);
            }
        }
        if (now != null && client.level != null) {
            deaths(client, player);
        }
        keys(client);
    }

    private void open(Minecraft client, ClientPacketListener connection) {
        IntegratedServer own = client.getSingleplayerServer();
        if (own != null) {
            store.openWorld(own.getWorldPath(LevelResource.ROOT).normalize());
            return;
        }
        ServerData info = connection.getServerData();
        if (info == null) {
            store.openServer(null);
        } else if (ServerState.realm(info)) {
            store.openServer(WorldKey.realm(info.name));
        } else if (info.isLan()) {
            store.openServer(WorldKey.lan(info.name));
        } else {
            ServerAddress address = ServerAddress.parseString(info.ip);
            store.openServer(WorldKey.server(address.getHost(), address.getPort(), LanGuest.read()));
        }
    }

    /** A dimension as the files name it. */
    public static String dimension(ResourceKey<Level> key) {
        return GameCompat.id(key).toString();
    }

    private static Spot spot(BlockPos pos, ResourceKey<Level> dimension) {
        return new Spot(pos.getX(), pos.getY(), pos.getZ(), WaypointsModule.dimension(dimension));
    }

    private void deaths(Minecraft client, LocalPlayer player) {
        GlobalPos told = player.getLastDeathLocation().orElse(null);
        Spot here = spot(player.blockPosition(), client.level.dimension());
        Spot died = watch.tick(player.isDeadOrDying(), here, told == null ? null : spot(told.pos(), told.dimension()));
        if (!isActive()) {
            return;
        }
        DeathPoint last = list().death();
        if (died != null) {
            list().setDeath(new DeathPoint(died.x(), died.y(), died.z(), died.dimension(), System.currentTimeMillis()));
            save();
        } else if (last != null && watch.reached(last, here)) {
            list().setDeath(null);
            save();
        }
    }

    // ---- the key --------------------------------------------------------------------------------

    private void keys(Minecraft client) {
        boolean pressed = false;
        while (key().consumeClick()) {
            pressed = true;
        }
        if (client.player == null || client.screen != null) {
            pressedAt = -1;
            return;
        }
        if (pressed && pressedAt < 0) {
            if (blocked() != null && isEnabled()) {
                Notices.show(Notices.Kind.BLOCKED, Txt.tr(nameKey()) + " · " + Txt.tr(blocked().translationKey()), 2400);
            } else if (isActive()) {
                pressedAt = Motion.millis();
            }
        }
        if (pressedAt < 0) {
            return;
        }
        if (!key().isDown()) {
            pressedAt = -1;
            place(client);
        } else if (Motion.millis() - pressedAt >= HOLD_MS) {
            pressedAt = -1;
            client.setScreen(new WaypointsScreen(null));
        }
    }

    /** Marks the block the player stands on; null when the list is full. */
    public Waypoint place(Minecraft client) {
        BlockPos pos = client.player.blockPosition();
        WaypointList list = list();
        int n = list.nextNumber(Txt.tr("phase-core.waypoint.auto", "%s"));
        int[] palette = Waypoint.palette();
        Waypoint mark = new Waypoint(Txt.tr("phase-core.waypoint.auto", n), pos.getX(), pos.getY(), pos.getZ(),
                dimension(client.level.dimension()), palette[(n - 1) % palette.length], true, System.currentTimeMillis());
        if (!list.add(mark)) {
            Notices.show(Notices.Kind.WARN, Txt.tr("phase-core.waypoint.full"), 2400);
            return null;
        }
        if (save()) {
            Notices.show(Notices.Kind.ON, Txt.tr("phase-core.waypoint.placed", mark.name()), 1800);
        }
        return mark;
    }

    /** Writes the list after a change; tells the player when it could not be written. */
    public boolean save() {
        try {
            store.save();
            return true;
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("Phase Core: could not save the marked places", e);
            Notices.show(Notices.Kind.WARN, Txt.tr("phase-core.waypoint.not_saved"), 3000);
            return false;
        }
    }

    // ---- the list -------------------------------------------------------------------------------

    @Override
    public String editorKey() {
        return "phase-core.waypoint.title";
    }

    @Override
    public boolean editorReady() {
        return Minecraft.getInstance().player != null && blocked() == null;
    }

    @Override
    public Screen editor(Screen parent) {
        return new WaypointsScreen(parent);
    }
}
