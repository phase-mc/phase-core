package dev.phasecore.waypoint;

import dev.phasecore.compat.ServerState;
import dev.phasecore.lan.LanGuest;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.world.level.storage.LevelResource;

import java.nio.file.Path;

/**
 * Where things of the world being played are kept.
 *
 * @param folder the folder of a world of one's own, null on a server
 * @param server the server by its {@link WorldKey}, null for a place without a name
 */
public record PlayedWorld(Path folder, String server) {
    public static PlayedWorld of(Minecraft client, ClientPacketListener connection) {
        IntegratedServer own = client.getSingleplayerServer();
        if (own != null) {
            return new PlayedWorld(own.getWorldPath(LevelResource.ROOT).normalize(), null);
        }
        ServerData info = connection.getServerData();
        if (info == null) {
            return new PlayedWorld(null, null);
        }
        if (ServerState.realm(info)) {
            return new PlayedWorld(null, WorldKey.realm(info.name));
        }
        if (info.isLan()) {
            return new PlayedWorld(null, WorldKey.lan(info.name));
        }
        ServerAddress address = ServerAddress.parseString(info.ip);
        return new PlayedWorld(null, WorldKey.server(address.getHost(), address.getPort(), LanGuest.read()));
    }
}
