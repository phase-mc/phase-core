package dev.phasecore.combat;

/**
 * Who may be a target of the marks, and which of two candidates wins. Free of game classes, so it is unit tested.
 */
public final class TargetRules {
    /** The game's own reach for an attack in survival, squared, with a little room for the last swing. */
    public static final double AIM_REACH_SQ = 4.5 * 4.5;
    /** A creature hit lately stays marked up to this far, squared. */
    public static final double HIT_REACH_SQ = 24 * 24;

    public enum Kind { PLAYER, HOSTILE, PASSIVE, OTHER }

    private TargetRules() {
    }

    /**
     * Whether a creature may carry the mark.
     *
     * @param playersOnly only players, no mobs
     * @param skipFriends friends never become a target
     */
    public static boolean eligible(Kind kind, boolean friend, boolean alive, boolean invisible, boolean spectator,
                                   boolean playersOnly, boolean skipFriends) {
        if (!alive || invisible || spectator) {
            return false;
        }
        if (friend && skipFriends) {
            return false;
        }
        return !playersOnly || kind == Kind.PLAYER;
    }

    /**
     * The target of this tick.
     *
     * @param aimMode  true: the creature under the crosshair counts too, and wins over an older hit
     * @param aimed    under the crosshair within reach and eligible, or null
     * @param hit      hit last and still kept and eligible, or null
     */
    public static <T> T choose(boolean aimMode, T aimed, T hit) {
        if (aimMode && aimed != null) {
            return aimed;
        }
        return hit;
    }

    /** How long a hit keeps the mark, in ticks: three seconds, like the card after a hit. */
    public static final int KEEP_AFTER_HIT = 60;
}
