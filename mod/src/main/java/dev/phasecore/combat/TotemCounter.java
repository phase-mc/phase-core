package dev.phasecore.combat;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Totems used per player since they last died or since this world was entered. A player's count starts again when
 * they die; every count starts again in another world (a server switch or another dimension).
 */
public final class TotemCounter {
    private final Map<UUID, Integer> pops = new HashMap<>();
    private Object world;

    /** A totem saved this player; returns how many they used so far. */
    public int pop(UUID player) {
        return player == null ? 0 : pops.merge(player, 1, Integer::sum);
    }

    public int count(UUID player) {
        return player == null ? 0 : pops.getOrDefault(player, 0);
    }

    /** The player died: the next totem counts from one again. */
    public void died(UUID player) {
        if (player != null) {
            pops.remove(player);
        }
    }

    /** Called with the current world every tick; another world (or none) clears every count. */
    public void world(Object current) {
        if (current != world) {
            world = current;
            pops.clear();
        }
    }

    public int players() {
        return pops.size();
    }
}
