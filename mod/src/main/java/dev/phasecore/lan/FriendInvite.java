package dev.phasecore.lan;

import dev.phasecore.hud.Notices;
import dev.phasecore.ui.render.Txt;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.network.chat.Component;
import net.minecraft.server.commands.PublishCommand;
import net.minecraft.util.HttpUtil;
//? if >=26.1 {
/*import net.minecraft.server.MinecraftServer;
*///?}
//? if <26.3 {
import net.minecraft.world.level.GameType;
//?}

import java.util.concurrent.CompletableFuture;

/**
 * «Invite a friend»: opens the world, starts Phase LAN in the tray, waits for the room code and copies the link.
 * Phase LAN creates the room itself when it sees the open world, and only its window lets new players in.
 */
public final class FriendInvite {
    /** What the panel shows for the player's own world. */
    public enum Step {
        /** Phase LAN is not installed: the world can only be opened to the local network. */
        LOCAL_ONLY,
        /** One press does everything. */
        READY_TO_INVITE,
        /** The room is being created or gets its code. */
        PREPARING,
        /** Phase LAN runs, but there is no room for this world. */
        NO_ROOM,
        /** The code service does not answer. */
        NO_CODE,
        /** Phase LAN is set to work on this PC only. */
        THIS_PC_ONLY,
        /** The link works. */
        SHARED,
        /** New players wait for an answer in the Phase LAN window. */
        KNOCKING
    }

    /** Phase LAN needs up to half a minute to start, notice the world and register the code. */
    static final long PATIENCE_MS = 45_000L;
    private static final int POLL_TICKS = 20;
    private static final double NOTICE_MS = 4200;

    private static volatile LanRoom room;
    private static volatile boolean reading;
    private static int ticks;
    /** When «Invite a friend» was pressed and the link is still to be copied; 0 when nothing is awaited. */
    private static long askedAt;
    /** When this world was first seen open. */
    private static long openSince;
    private static int knocking;

    private FriendInvite() {
    }

    /** The room of this world, or null. */
    public static LanRoom room(Minecraft client) {
        LanRoom r = room;
        return r != null && r.port() > 0 && r.port() == LanStatus.openPort(client) ? r : null;
    }

    static Step step(boolean open, LanStatus.Desktop desktop, LanRoom room, long waited) {
        if (open && room != null) {
            if (room.waiting() > 0) {
                return Step.KNOCKING;
            }
            return switch (room.invite()) {
                case READY -> Step.SHARED;
                case PENDING -> Step.PREPARING;
                case UNAVAILABLE -> Step.NO_CODE;
                case OFF -> Step.THIS_PC_ONLY;
            };
        }
        if (desktop == LanStatus.Desktop.NOT_INSTALLED || desktop == LanStatus.Desktop.UNSUPPORTED) {
            return Step.LOCAL_ONLY;
        }
        if (!open) {
            return Step.READY_TO_INVITE;
        }
        if (waited < PATIENCE_MS) {
            return desktop == LanStatus.Desktop.RUNNING || askedAt != 0 ? Step.PREPARING : Step.READY_TO_INVITE;
        }
        return desktop == LanStatus.Desktop.STOPPED ? Step.READY_TO_INVITE : Step.NO_ROOM;
    }

    public static Step step(Minecraft client) {
        long since = Math.max(askedAt, openSince);
        long waited = since == 0 ? 0 : System.currentTimeMillis() - since;
        return step(LanStatus.openPort(client) > 0, LanStatus.desktop(), room(client), waited);
    }

    /** The player asked for the link: it is copied as soon as it works. */
    public static boolean awaited() {
        return askedAt != 0;
    }

    /** Runs on the button. Returns the key of a short answer for the player. */
    public static String start(Minecraft client) {
        IntegratedServer server = client.getSingleplayerServer();
        if (server == null || !server.isPublished() && !publish(client, server)) {
            return "phase-core.network.world.failed";
        }
        if (copy(client)) {
            return "phase-core.invite.copied";
        }
        if (LanStatus.desktop() != LanStatus.Desktop.RUNNING && !LanStatus.launchDesktop(true)) {
            return "phase-core.network.desktop.failed";
        }
        askedAt = System.currentTimeMillis();
        return "phase-core.invite.preparing";
    }

    /** Copies the link; false while there is no working code. */
    public static boolean copy(Minecraft client) {
        LanRoom r = room(client);
        if (r == null || r.link() == null) {
            return false;
        }
        askedAt = 0;
        client.keyboardHandler.setClipboard(r.link());
        return true;
    }

    public static boolean publish(Minecraft client, IntegratedServer server) {
        int port = HttpUtil.getAvailablePort();
        //? if >=26.3 {
        /*boolean ok = server.publishServer(MinecraftServer.MultiplayerScope.LAN, false, port);
        *///?} else {
        GameType mode = client.gameMode != null ? client.gameMode.getPlayerMode() : GameType.SURVIVAL;
        //? if >=26.2 {
        /*boolean ok = server.publishServer(MinecraftServer.MultiplayerScope.LAN, mode, false, port);
        *///?} else {
        boolean ok = server.publishServer(mode, false, port);
        //?}
        //?}
        Component text = ok ? PublishCommand.getSuccessMessage(port) : Component.translatable("commands.publish.failed");
        client.gui.getChat().addMessage(text);
        client.updateTitle();
        return ok;
    }

    public static void tick(Minecraft client) {
        if (LanStatus.openPort(client) <= 0) {
            // the world closed: nothing is awaited any more
            askedAt = 0;
            openSince = 0;
            knocking = 0;
            room = null;
            return;
        }
        if (openSince == 0) {
            openSince = System.currentTimeMillis();
        }
        if (++ticks >= POLL_TICKS && !reading) {
            ticks = 0;
            reading = true;
            CompletableFuture.runAsync(() -> {
                try {
                    room = LanRoom.read().orElse(null);
                } finally {
                    reading = false;
                }
            }, Util.ioPool());
        }
        if (askedAt != 0) {
            if (copy(client)) {
                Notices.show(Notices.Kind.INFO, Txt.tr("phase-core.invite.copied"), NOTICE_MS);
            } else if (System.currentTimeMillis() - askedAt > PATIENCE_MS) {
                askedAt = 0;
                Notices.show(Notices.Kind.WARN, Txt.tr("phase-core.invite.late"), NOTICE_MS);
            }
        }
        LanRoom r = room(client);
        int now = r == null ? 0 : r.waiting();
        if (now > knocking) {
            Notices.show(Notices.Kind.INFO, Txt.tr("phase-core.invite.knock"), NOTICE_MS);
        }
        knocking = now;
    }
}
