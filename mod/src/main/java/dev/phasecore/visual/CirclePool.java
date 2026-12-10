package dev.phasecore.visual;

import dev.phasecore.ui.core.Easing;

import java.util.Arrays;

/**
 * Rings of the jumps in fixed arrays: at most {@link #MAX} at once, each lives {@link #LIFE_MS}. When every slot is busy
 * the oldest ring gives its slot to the new one. The radius grows with ease-out cubic, the ring fades as it grows.
 */
public final class CirclePool {
    public static final int MAX = 16;
    public static final float LIFE_MS = 600f;

    private final double[] x = new double[MAX];
    private final double[] y = new double[MAX];
    private final double[] z = new double[MAX];
    private final double[] born = new double[MAX];

    public CirclePool() {
        clear();
    }

    public void clear() {
        Arrays.fill(born, Double.NEGATIVE_INFINITY);
    }

    public int capacity() {
        return MAX;
    }

    /** Takes a free slot, or the oldest one, and returns it. */
    public int spawn(double px, double py, double pz, double now) {
        int slot = -1;
        int oldest = 0;
        for (int i = 0; i < MAX; i++) {
            if (!alive(i, now)) {
                slot = i;
                break;
            }
            if (born[i] < born[oldest]) {
                oldest = i;
            }
        }
        if (slot < 0) {
            slot = oldest;
        }
        x[slot] = px;
        y[slot] = py;
        z[slot] = pz;
        born[slot] = now;
        return slot;
    }

    public boolean alive(int i, double now) {
        double age = now - born[i];
        return age >= 0 && age < LIFE_MS;
    }

    public int live(double now) {
        int n = 0;
        for (int i = 0; i < MAX; i++) {
            if (alive(i, now)) {
                n++;
            }
        }
        return n;
    }

    /** Share of the life that has passed, 0..1. */
    public float progress(int i, double now) {
        return (float) Math.max(0.0, Math.min(1.0, (now - born[i]) / LIFE_MS));
    }

    /** Share of the full radius at progress {@code p}: ease-out cubic. */
    public static float grow(float p) {
        return Easing.outCubic(Easing.clamp01(p));
    }

    /** Opacity at progress {@code p}: full at the start, gone at the end, fading faster as the ring slows. */
    public static float fade(float p) {
        float t = Easing.clamp01(p);
        return 1f - t * t * (3f - 2f * t);
    }

    public double x(int i) {
        return x[i];
    }

    public double y(int i) {
        return y[i];
    }

    public double z(int i) {
        return z[i];
    }
}
