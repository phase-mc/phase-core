package dev.phasecore.visual;

import dev.phasecore.combat.ParticlePool;

/**
 * The motes around the player: a pool of at most {@link #MAX} and a steady spawn budget. The field has its own clock,
 * which stands while the game is paused, so motes neither move nor age behind a pause.
 */
public final class AmbientField {
    public static final int MAX = 64;

    public final ParticlePool pool = new ParticlePool(MAX);
    private double clock;
    private float budget;

    /** Milliseconds on the field's own clock. */
    public double now() {
        return clock;
    }

    /** Moves the clock unless the game is paused. */
    public void advance(float seconds, boolean paused) {
        if (!paused && seconds > 0f) {
            clock += Math.min(0.25f, seconds) * 1000.0;
        }
    }

    public void clear() {
        pool.clear();
        budget = 0f;
    }

    /**
     * How many motes to spawn this frame so about {@code wanted} live at once, each living {@code lifeSeconds} on
     * average. Never more than the free room of the pool.
     */
    public int due(float seconds, int wanted, float lifeSeconds) {
        int target = Math.max(0, Math.min(MAX, wanted));
        int live = pool.live(clock);
        if (target == 0 || seconds <= 0f) {
            budget = 0f;
            return 0;
        }
        budget += Math.min(0.25f, seconds) * target / Math.max(0.1f, lifeSeconds);
        int n = (int) budget;
        budget -= n;
        return Math.max(0, Math.min(n, target - live));
    }

    /** Motes wanted for a density of 0..1. */
    public static int wanted(float density) {
        return Math.round(MAX * Math.max(0f, Math.min(1f, density)));
    }
}
