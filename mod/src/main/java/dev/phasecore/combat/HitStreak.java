package dev.phasecore.combat;

/** Hits in a row without taking one, and how far the last of them reached. */
public final class HitStreak {
    /** A pause this long ends the row. */
    public static final double KEEP_MS = 3_000;
    /** The reach stays readable this long after a hit. */
    public static final double REACH_MS = 5_000;

    private int hits;
    private double reach = -1;
    private double at = Double.NEGATIVE_INFINITY;

    /** @param distance from the eyes to the point hit, in blocks; below zero when it is not known */
    public void hit(double distance, double now) {
        hits = now - at > KEEP_MS ? 1 : hits + 1;
        reach = distance;
        at = now;
    }

    /** The player took damage from someone. */
    public void taken() {
        hits = 0;
    }

    public void clear() {
        hits = 0;
        reach = -1;
        at = Double.NEGATIVE_INFINITY;
    }

    public int hits(double now) {
        return now - at > KEEP_MS ? 0 : hits;
    }

    /** Below zero when there is nothing to show. */
    public double reach(double now) {
        return now - at > REACH_MS ? -1 : reach;
    }
}
