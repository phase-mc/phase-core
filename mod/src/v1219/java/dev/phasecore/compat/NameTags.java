package dev.phasecore.compat;

import dev.phasecore.visual.Nametags;
import net.minecraft.world.entity.Entity;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

/**
 * Names above players on their way through the game: it takes them all first and draws them later, without the player they
 * belong to. This remembers whose name is being taken now and which of the taken texts get a shadow.
 */
public final class NameTags {
    private static final Set<Object> SHADOWED = Collections.newSetFromMap(new IdentityHashMap<>());
    private static Entity owner;

    private NameTags() {
    }

    public static void begin(Entity entity) {
        owner = entity;
    }

    public static void end() {
        owner = null;
    }

    public static float size() {
        return Nametags.size(owner);
    }

    public static float plate(float game) {
        return Nametags.plate(owner, game);
    }

    /** The text drawn over the plate. */
    public static void bright(Object text) {
        if (Nametags.shadow(owner, false)) {
            SHADOWED.add(text);
        }
    }

    public static boolean shadow(Object text, boolean game) {
        return game || SHADOWED.contains(text);
    }

    /** All names taken so far are drawn. */
    public static void drawn() {
        SHADOWED.clear();
    }
}
