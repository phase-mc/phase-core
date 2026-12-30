package dev.phasecore.compat;

import dev.phasecore.visual.Nametags;
import net.minecraft.world.entity.Entity;
//? if <26.3 {

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
//?}

/**
 * Names above players on their way through the game: it takes the texts without the player they belong to. This remembers
 * whose name is being taken now.
 */
public final class NameTags {
    //? if <26.3 {
    /** The game draws the names later: these taken texts get a shadow then. */
    private static final Set<Object> SHADOWED = Collections.newSetFromMap(new IdentityHashMap<>());
    /** More names than a frame has: the ones the game took and never drew. */
    private static final int FORGOTTEN = 1024;
    //?}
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

    //? if >=26.3 {
    /*/^* Whether the text drawn over the plate has a shadow. ^/
    public static boolean shadow(boolean game) {
        return Nametags.shadow(owner, game);
    }
    *///?} else {
    /** The text drawn over the plate. */
    public static void bright(Object text) {
        if (Nametags.shadow(owner, false)) {
            if (SHADOWED.size() >= FORGOTTEN) {
                SHADOWED.clear();
            }
            SHADOWED.add(text);
        }
    }

    /** Whether this text, drawn now, has a shadow. */
    public static boolean shadow(Object text, boolean game) {
        return SHADOWED.remove(text) || game;
    }
    //?}
}
