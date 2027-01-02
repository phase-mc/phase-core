package dev.phasecore.storage;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A container the player opened and what lay in it then.
 *
 * @param other the second half of a double chest, null for everything else
 * @param block the block as the game names it
 * @param name  the name given to the container on an anvil, else null
 * @param seen  when it was closed last
 */
public record Storage(Spot at, Spot other, String dimension, String block, String name, long seen, List<StoredItem> items) {
    public static final String ENDER_CHEST = "minecraft:ender_chest";

    /** A block of the world. */
    public record Spot(int x, int y, int z) {
        /** The half of a double chest that stands for both: the same one whichever was clicked. */
        boolean before(Spot o) {
            return x != o.x ? x < o.x : y != o.y ? y < o.y : z < o.z;
        }
    }

    public Storage {
        items = List.copyOf(items);
    }

    /** The two halves in their fixed order. */
    public static Storage of(Spot at, Spot other, String dimension, String block, String name, long seen, List<StoredItem> items) {
        boolean swap = other != null && other.before(at);
        return new Storage(swap ? other : at, swap ? at : other, dimension, block, name, seen, merged(items));
    }

    /** An ender chest holds the same things wherever it stands, so a world remembers only one. */
    public boolean ender() {
        return ENDER_CHEST.equals(block);
    }

    public boolean covers(Spot spot, String in) {
        return dimension.equals(in) && (at.equals(spot) || spot.equals(other));
    }

    /** Whether both are the same container, or one took the place of the other. */
    boolean replaces(Storage old) {
        if (ender() && old.ender()) {
            return true;
        }
        return old.covers(at, dimension) || other != null && old.covers(other, dimension);
    }

    public double centerX() {
        return (at.x + (other == null ? at.x : other.x)) / 2.0 + 0.5;
    }

    public double centerY() {
        return at.y + 0.5;
    }

    public double centerZ() {
        return (at.z + (other == null ? at.z : other.z)) / 2.0 + 0.5;
    }

    static List<StoredItem> merged(List<StoredItem> items) {
        Map<StoredItem, StoredItem> out = new LinkedHashMap<>();
        for (StoredItem item : items) {
            out.merge(item.kind(), item, (a, b) -> a.plus(b.count()));
        }
        return List.copyOf(out.values());
    }
}
