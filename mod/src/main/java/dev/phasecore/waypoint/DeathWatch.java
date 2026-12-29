package dev.phasecore.waypoint;

import java.util.Objects;

/**
 * Tells when the player died and where. The moment of death gives the player's own position; when the game brought
 * the player back at once and no dead tick was seen, the place comes from the last death the server names. Free of
 * game classes, so it is unit tested.
 */
public final class DeathWatch {
    /** Ticks after a join or a respawn while the position is not to be trusted yet. */
    static final int SETTLE = 20;
    /** This close to the place of death, in blocks, the way there is found. */
    static final int REACHED = 3;

    /** A block of a dimension. */
    public record Spot(int x, int y, int z, String dimension) {
    }

    private boolean started;
    private boolean dead;
    private boolean counted;
    private Spot known;
    private int alive;
    private int age;

    /** A new connection: what happened before it is not a death of this session. */
    public void reset() {
        started = false;
        dead = false;
        counted = false;
        known = null;
        alive = 0;
        age = 0;
    }

    /**
     * One client tick.
     * @param here where the player stands
     * @param last the last death the server told about, or null
     * @return the place of a death that has just happened, or null
     */
    public Spot tick(boolean isDead, Spot here, Spot last) {
        if (!started) {
            started = true;
            known = last;
            dead = isDead;
            // joined on the death screen: that death is an old one, and the server will name nothing new
            return null;
        }
        age++;
        if (isDead) {
            alive = 0;
            if (dead) {
                return null;
            }
            dead = true;
            // right after a join the health comes a moment later than the player, so it may still be that old death;
            // a new one is named by the server at the respawn
            counted = age >= SETTLE;
            return counted ? here : null;
        }
        boolean told = !Objects.equals(last, known);
        known = last;
        dead = false;
        alive++;
        if (counted) {
            // the server names the death already seen, at the respawn or a little later
            counted = !told && alive < SETTLE;
            return null;
        }
        return told ? last : null;
    }

    /** Whether the player has come back to the place of death. */
    public boolean reached(DeathPoint death, Spot here) {
        return !dead && alive >= SETTLE && death.dimension().equals(here.dimension())
                && Math.abs(death.x() - here.x()) <= REACHED && Math.abs(death.y() - here.y()) <= REACHED
                && Math.abs(death.z() - here.z()) <= REACHED;
    }
}
