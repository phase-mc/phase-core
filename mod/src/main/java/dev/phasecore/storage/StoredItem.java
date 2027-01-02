package dev.phasecore.storage;

import dev.phasecore.search.SearchText;

/**
 * Equal stacks of a container put together.
 *
 * @param id    the item as the game names it, {@code minecraft:diamond}
 * @param count how many of them lay there
 * @param name  the name the stack carried when it is not the usual one of its item, else null
 * @param text  what the search looks through, already passed through {@link SearchText#normalize}
 * @param box   the name of the shulker box or bundle the stack lay in, null right in the container
 */
public record StoredItem(String id, int count, String name, String text, String box) {
    public StoredItem {
        count = Math.max(1, count);
    }

    /** The same thing whatever its number, to find equal stacks. */
    StoredItem kind() {
        return new StoredItem(id, 1, name, text, box);
    }

    StoredItem plus(int more) {
        return new StoredItem(id, count + more, name, text, box);
    }
}
