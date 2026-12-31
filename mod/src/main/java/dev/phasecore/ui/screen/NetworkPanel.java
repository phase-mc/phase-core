package dev.phasecore.ui.screen;

import dev.phasecore.lan.FriendInvite;
import dev.phasecore.lan.LanRoom;
import dev.phasecore.lan.LanStatus;
import dev.phasecore.ui.Ui;
import dev.phasecore.ui.W;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.core.ThemeAccent;
import dev.phasecore.ui.render.Gfx;
import dev.phasecore.ui.render.Icons;
import dev.phasecore.ui.render.Icons.Icon;
import dev.phasecore.ui.render.Txt;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
//? if >=26.3 {
/*import net.minecraft.client.gui.screens.WorldOptionsScreen;
*///?} else if >=26.1 {
/*import net.minecraft.client.gui.screens.options.WorldOptionsScreen;
*///?} else {
import net.minecraft.client.gui.screens.ShareToLanScreen;
//?}
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.server.IntegratedServer;

import java.util.List;
import java.util.Optional;

/**
 * "Network / Phase LAN": honest status of everything needed to play with friends, with real actions only.
 * Used as a lobby tab and as an in-game screen.
 */
public final class NetworkPanel {
    public static final String SITE = "https://phase.yeskendir.com";
    private final PhaseScreen screen;
    private final Runnable chooseWorld;

    public NetworkPanel(PhaseScreen screen, Runnable chooseWorld) {
        this.screen = screen;
        this.chooseWorld = chooseWorld;
    }

    public void render(Gfx g, Ui ui, float x, float y, float w, float h) {
        Minecraft client = Minecraft.getInstance();
        float colW = Math.min(w - 32, 440);
        float cx = x + (w - colW) / 2f;
        float cy = y + 14;
        Txt.drawBold(g, Txt.tr("phase-core.network.title"), cx, cy, Txt.TITLE, Colors.BONE);
        cy += Txt.height(g, Txt.TITLE) + 6;
        for (String line : Txt.wrap(g, Txt.tr("phase-core.network.subtitle"), Txt.SMALL, colW, 2)) {
            Txt.draw(g, line, cx, cy, Txt.SMALL, Colors.DUST);
            cy += 8;
        }
        cy += 8;
        float gap = 6;
        cy += worldCard(g, ui, client, cx, cy, colW) + gap;
        cy += companionCard(g, ui, cx, cy, colW) + gap;
        cy += desktopCard(g, ui, cx, cy, colW) + gap;
        voiceCard(g, ui, cx, cy, colW);
    }

    private float card(Gfx g, Ui ui, String id, float x, float y, float w, float h, Icon icon, String title, int dot,
                       String status, List<String> body) {
        float hv = ui.hover(id + "#card");
        ui.click(id + "#card", x, y, w, h, () -> {
        });
        W.card(g, x, y, w, h, hv * 0.4f, false);
        g.round(x + 10, y + 10, 22, 22, 5f, 0x10EDE9E1);
        Icons.draw(g, icon, x + 21, y + 21, 12f, Colors.BONE);
        Txt.drawBold(g, title, x + 40, y + 11, Txt.BODY, Colors.BONE);
        float sw = Txt.widthBold(g, title, Txt.BODY);
        W.dot(g, x + 40 + sw + 8, y + 15, dot, dot == Colors.OK);
        Txt.draw(g, status, x + 40 + sw + 14, y + 12, Txt.SMALL, dot == Colors.OK ? Colors.BONE : Colors.DUST);
        float ly = y + 24;
        for (String line : body) {
            Txt.draw(g, line, x + 40, ly, Txt.SMALL, Colors.DUST);
            ly += 8;
        }
        return h;
    }

    private float worldCard(Gfx g, Ui ui, Minecraft client, float x, float y, float w) {
        IntegratedServer server = client.getSingleplayerServer();
        int port = LanStatus.openPort(client);
        String title = Txt.tr("phase-core.network.world");
        String status;
        int dot;
        List<String> body;
        if (client.level == null) {
            status = Txt.tr("phase-core.network.world.none");
            dot = Colors.ASH;
            body = Txt.wrap(g, Txt.tr("phase-core.network.world.none_hint"), Txt.SMALL, w - 150, 2);
            float h = cardHeight(body);
            card(g, ui, "world", x, y, w, h, Icon.WORLD, title, dot, status, body);
            String label = Txt.tr("phase-core.network.world.choose");
            float bw = W.labelWidth(g, label, null, Txt.BODY) + 24;
            W.secondary(ui, g, "world#choose", x + w - bw - 10, y + (h - W.SMALL_H) / 2f, bw, W.SMALL_H, label, null, true, chooseWorld);
            return h;
        }
        if (server == null) {
            ServerData info = client.getCurrentServer();
            status = Txt.tr("phase-core.network.world.remote");
            dot = Colors.OK;
            String name = info != null ? info.name : Txt.tr("phase-core.network.world.server");
            body = Txt.wrap(g, Txt.tr("phase-core.network.world.remote_hint", name), Txt.SMALL, w - 60, 2);
            return card(g, ui, "world", x, y, w, cardHeight(body), Icon.WORLD, title, dot, status, body);
        }
        boolean open = port > 0;
        LanRoom room = FriendInvite.room(client);
        FriendInvite.Step step = FriendInvite.step(client);
        dot = !open ? Colors.ASH : step == FriendInvite.Step.KNOCKING ? ThemeAccent.current() : Colors.OK;
        status = !open ? Txt.tr("phase-core.network.world.closed")
                : room == null || room.code() == null ? Txt.tr("phase-core.network.world.open", port)
                : Txt.tr("phase-core.invite.status", room.code(), room.players(), Math.max(room.players(), room.maxPlayers()));
        body = Txt.wrap(g, Txt.tr(switch (step) {
            case LOCAL_ONLY -> open ? "phase-core.network.world.open_hint" : "phase-core.network.world.closed_hint";
            case READY_TO_INVITE -> "phase-core.invite.hint";
            case PREPARING -> FriendInvite.awaited() ? "phase-core.invite.preparing" : "phase-core.invite.soon";
            case NO_ROOM -> "phase-core.invite.no_room";
            case NO_CODE -> "phase-core.invite.no_code";
            case THIS_PC_ONLY -> "phase-core.invite.this_pc";
            case SHARED -> "phase-core.invite.shared";
            case KNOCKING -> "phase-core.invite.knock";
        }), Txt.SMALL, w - 60, 2);
        String label = switch (step) {
            case LOCAL_ONLY -> open ? null : "phase-core.network.world.open_now";
            case READY_TO_INVITE -> "phase-core.invite.start";
            case PREPARING -> null;
            case NO_ROOM, NO_CODE, THIS_PC_ONLY, KNOCKING -> "phase-core.invite.show";
            case SHARED -> "phase-core.invite.copy";
        };
        Runnable action = switch (step) {
            case LOCAL_ONLY -> () -> screen.toast(FriendInvite.publish(client, server)
                    ? Txt.tr("phase-core.network.world.opened", LanStatus.openPort(client)) : Txt.tr("phase-core.network.world.failed"));
            case READY_TO_INVITE -> () -> screen.toast(Txt.tr(FriendInvite.start(client)));
            case SHARED -> () -> screen.toast(Txt.tr(FriendInvite.copy(client) ? "phase-core.invite.copied" : "phase-core.invite.preparing"));
            default -> () -> {
                if (!LanStatus.launchDesktop()) {
                    screen.toast(Txt.tr("phase-core.network.desktop.failed"));
                }
            };
        };
        boolean buttons = label != null || !open;
        float h = cardHeight(body) + (buttons ? W.BUTTON_H + 10 : 0);
        card(g, ui, "world", x, y, w, h, Icon.WORLD, title, dot, status, body);
        float bx = x + 40;
        float by = y + h - W.BUTTON_H - 10;
        if (label != null) {
            String text = Txt.tr(label);
            float bw = W.labelWidth(g, text, null, Txt.BODY) + 28;
            W.primary(ui, g, "world#open", bx, by, bw, W.BUTTON_H, text, null, true, action);
            bx += bw + 6;
        }
        if (!open) {
            String more = Txt.tr("phase-core.network.world.options");
            W.secondary(ui, g, "world#more", bx, by, W.labelWidth(g, more, null, Txt.BODY) + 24, W.BUTTON_H, more, null, true,
                    //? if >=26.1 {
                    /*() -> client.gui.setScreen(new WorldOptionsScreen(screen, client.level)));
                    *///?} else {
                    () -> client.setScreen(new ShareToLanScreen(screen)));
                    //?}
        }
        return h;
    }

    private float companionCard(Gfx g, Ui ui, float x, float y, float w) {
        Optional<String> version = LanStatus.companionVersion();
        String status = version.map(v -> Txt.tr("phase-core.network.companion.on", v))
                .orElse(Txt.tr("phase-core.network.companion.off"));
        List<String> body = Txt.wrap(g, Txt.tr(version.isPresent() ? "phase-core.network.companion.on_hint"
                : "phase-core.network.companion.off_hint"), Txt.SMALL, w - 60, 2);
        return card(g, ui, "companion", x, y, w, cardHeight(body), Icon.NODES, "Phase Companion",
                version.isPresent() ? Colors.OK : Colors.ASH, status, body);
    }

    private float desktopCard(Gfx g, Ui ui, float x, float y, float w) {
        LanStatus.Desktop state = LanStatus.desktop();
        String key = switch (state) {
            case RUNNING -> "running";
            case STOPPED -> "stopped";
            case NOT_INSTALLED -> "missing";
            case UNSUPPORTED -> "unsupported";
            case UNKNOWN -> "checking";
        };
        String status = Txt.tr("phase-core.network.desktop." + key);
        int dot = state == LanStatus.Desktop.RUNNING ? Colors.OK : Colors.ASH;
        String label = null;
        Runnable action = null;
        if (state == LanStatus.Desktop.STOPPED) {
            label = Txt.tr("phase-core.network.desktop.launch");
            action = () -> screen.toast(Txt.tr(LanStatus.launchDesktop() ? "phase-core.network.desktop.started"
                    : "phase-core.network.desktop.failed"));
        } else if (state == LanStatus.Desktop.NOT_INSTALLED || state == LanStatus.Desktop.UNSUPPORTED) {
            label = Txt.tr("phase-core.network.desktop.site");
            //? if >=26.1 {
            /*action = () -> ConfirmLinkScreen.confirmLinkNow(screen, java.net.URI.create(SITE));
            *///?} else if >=1.21 {
            action = () -> ConfirmLinkScreen.confirmLinkNow(screen, SITE);
            //?} else {
            /*action = () -> ConfirmLinkScreen.confirmLinkNow(SITE, screen, true);
            *///?}
        }
        float bw = label == null ? 0 : W.labelWidth(g, label, null, Txt.BODY) + 24;
        List<String> body = Txt.wrap(g, Txt.tr("phase-core.network.desktop.hint"), Txt.SMALL, w - 60 - bw, 2);
        float h = cardHeight(body);
        card(g, ui, "desktop", x, y, w, h, Icon.GLOBE, Txt.tr("phase-core.network.desktop"), dot, status, body);
        if (label != null) {
            W.secondary(ui, g, "desktop#act", x + w - bw - 10, y + (h - W.SMALL_H) / 2f, bw, W.SMALL_H, label, null, true, action);
        }
        return h;
    }

    private float voiceCard(Gfx g, Ui ui, float x, float y, float w) {
        Optional<String> version = LanStatus.voiceChatVersion();
        String status = Txt.tr(version.isPresent() ? "phase-core.network.voice.on" : "phase-core.network.voice.off");
        List<String> body = Txt.wrap(g, version.map(v -> Txt.tr("phase-core.network.voice.on_hint", v))
                .orElse(Txt.tr("phase-core.network.voice.off_hint")), Txt.SMALL, w - 60, 2);
        return card(g, ui, "voice", x, y, w, cardHeight(body), Icon.MIC, Txt.tr("phase-core.network.voice"),
                version.isPresent() ? Colors.OK : Colors.ASH, status, body);
    }

    private static float cardHeight(List<String> body) {
        return Math.max(42, 26 + body.size() * 8 + 8);
    }
}
