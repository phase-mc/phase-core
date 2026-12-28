package dev.phasecore.compat;

import dev.phasecore.visual.Nametags;
import net.minecraft.world.entity.Entity;


/**
 * Names above players on their way through the game: it takes the texts without the player they belong to. This remembers
 * whose name is being taken now.
 */
public final class NameTags {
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

    /** Whether the text drawn over the plate has a shadow. */
    public static boolean shadow(boolean game) {
        return Nametags.shadow(owner, game);
    }
}
