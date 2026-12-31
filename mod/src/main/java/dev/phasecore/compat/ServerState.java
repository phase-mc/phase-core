package dev.phasecore.compat;

import net.minecraft.client.multiplayer.ServerData;
//? if <1.21 {
/*import net.minecraft.network.chat.contents.TranslatableContents;

import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
*///?}

/** What is known about a server of the list. Versions before 1.21 do not keep it with the server, so it is kept here. */
public enum ServerState {
    UNKNOWN, PINGING, UNREACHABLE, INCOMPATIBLE, ONLINE;

    //? if <1.21
    /*private static final Map<ServerData, ServerState> STATES = Collections.synchronizedMap(new WeakHashMap<>());*/

    public static ServerState of(ServerData server) {
        //? if >=1.21 {
        return switch (server.state()) {
            case INITIAL -> UNKNOWN;
            case PINGING -> PINGING;
            case UNREACHABLE -> UNREACHABLE;
            case INCOMPATIBLE -> INCOMPATIBLE;
            case SUCCESSFUL -> ONLINE;
        };
        //?} else {
        /*ServerState state = STATES.getOrDefault(server, UNKNOWN);
        if (state != PINGING) {
            return state;
        }
        if (server.ping >= 0) {
            return server.protocol == GameCompat.protocol() ? ONLINE : INCOMPATIBLE;
        }
        return server.motd != null && server.motd.getContents() instanceof TranslatableContents text
                && "multiplayer.status.cannot_connect".equals(text.getKey()) ? UNREACHABLE : PINGING;
        *///?}
    }

    public void set(ServerData server) {
        //? if >=1.21 {
        server.setState(switch (this) {
            case UNKNOWN -> ServerData.State.INITIAL;
            case PINGING -> ServerData.State.PINGING;
            case UNREACHABLE -> ServerData.State.UNREACHABLE;
            case INCOMPATIBLE -> ServerData.State.INCOMPATIBLE;
            case ONLINE -> ServerData.State.SUCCESSFUL;
        });
        //?} else {
        /*if (this == PINGING) {
            server.ping = -1;
            server.motd = null;
        }
        STATES.put(server, this);
        *///?}
    }

    /** A Realm of the player, which has no address of its own. */
    public static boolean realm(ServerData server) {
        //? if >=1.21 {
        return server.isRealm();
        //?} else {
        /*return net.minecraft.client.Minecraft.getInstance().isConnectedToRealms();
        *///?}
    }
}
