package dev.phasecore.policy;

import java.net.InetAddress;

/**
 * Where the player is now, as far as the client knows.
 *
 * @param integrated the world runs in this client (single player, or the host of a LAN world)
 * @param lan        the server came from the "local network" list
 * @param host       address the client really connected to; null when unknown
 * @param listed     address stored with the server entry; stays the old one after a server transfer
 * @param remote     IP address of the connection; null when unknown
 */
public record Where(boolean integrated, boolean lan, String host, String listed, InetAddress remote) {
    public static final Where OWN_WORLD = new Where(true, false, null, null, null);
}
