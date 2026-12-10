package dev.phasecore.policy;

import java.lang.ref.WeakReference;

/**
 * Remembers which address belongs to which connection. A server transfer keeps the old server entry, so the
 * address given to the connect screen is the only honest one; a proxy that only re-enters the configuration
 * phase keeps the same connection and therefore the same address.
 */
public final class ServerSession {
    private String pending;
    private String host;
    private WeakReference<Object> connection = new WeakReference<>(null);

    /** The client starts connecting to an address. */
    public void connecting(String address) {
        pending = address;
    }

    /**
     * The player entered a world over {@code current}; returns true when this is a new connection.
     *
     * @param named false when this kind of connection does not go through the connect screen
     */
    public boolean joined(Object current, boolean named) {
        boolean fresh = current == null || connection.get() != current;
        if (fresh) {
            host = named ? pending : null;
            pending = null;
            connection = new WeakReference<>(current);
        }
        return fresh;
    }

    /** Address of the current connection; null when it is not known. */
    public String host() {
        return host;
    }
}
