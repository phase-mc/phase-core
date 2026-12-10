package dev.phasecore.combat;

import java.util.Arrays;

/**
 * Particles of Phase effects in fixed arrays: at most {@link #MAX} at once, nothing allocated after the start. Motion is
 * a closed formula of the real time since the spawn (start, speed with drag, gravity), so any frame rate shows the same
 * path. When every slot is busy the oldest particle gives its slot to the new one.
 */
public final class ParticlePool {
    public static final int MAX = 96;

    private final int capacity;
    private final double[] x;
    private final double[] y;
    private final double[] z;
    private final float[] vx;
    private final float[] vy;
    private final float[] vz;
    private final float[] gravity;
    private final float[] drag;
    private final double[] born;
    private final float[] life;
    private final float[] size;
    private final int[] kind;
    private final int[] color;
    private final float[] seed;

    public ParticlePool(int capacity) {
        this.capacity = Math.max(1, Math.min(MAX, capacity));
        x = new double[this.capacity];
        y = new double[this.capacity];
        z = new double[this.capacity];
        vx = new float[this.capacity];
        vy = new float[this.capacity];
        vz = new float[this.capacity];
        gravity = new float[this.capacity];
        drag = new float[this.capacity];
        born = new double[this.capacity];
        life = new float[this.capacity];
        size = new float[this.capacity];
        kind = new int[this.capacity];
        color = new int[this.capacity];
        seed = new float[this.capacity];
        clear();
    }

    public int capacity() {
        return capacity;
    }

    public void clear() {
        Arrays.fill(born, Double.NEGATIVE_INFINITY);
        Arrays.fill(life, 0f);
    }

    /**
     * Takes a free slot, or the oldest one, and returns it.
     *
     * @param lifeMs  how long the particle lives
     * @param gravity blocks per second², positive falls, negative rises
     * @param drag    how fast the start speed dies down, per second
     */
    public int spawn(double now, double px, double py, double pz, float svx, float svy, float svz, float gravity, float drag,
                     float lifeMs, float size, int kind, int color, float seed) {
        int slot = -1;
        int oldest = 0;
        for (int i = 0; i < capacity; i++) {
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
        vx[slot] = svx;
        vy[slot] = svy;
        vz[slot] = svz;
        this.gravity[slot] = gravity;
        this.drag[slot] = Math.max(0f, drag);
        born[slot] = now;
        life[slot] = Math.max(1f, lifeMs);
        this.size[slot] = size;
        this.kind[slot] = kind;
        this.color[slot] = color;
        this.seed[slot] = seed;
        return slot;
    }

    public boolean alive(int i, double now) {
        double age = now - born[i];
        return age >= 0 && age < life[i];
    }

    /** Particles alive now. */
    public int live(double now) {
        int n = 0;
        for (int i = 0; i < capacity; i++) {
            if (alive(i, now)) {
                n++;
            }
        }
        return n;
    }

    /** Share of the life that has passed, 0..1. */
    public float progress(int i, double now) {
        return (float) Math.max(0.0, Math.min(1.0, (now - born[i]) / life[i]));
    }

    /** Distance covered along a start speed of 1 after {@code t} seconds with this drag. */
    static float travel(float t, float drag) {
        return drag < 1e-4f ? t : (float) ((1.0 - Math.exp(-drag * t)) / drag);
    }

    public double x(int i, double now) {
        float t = seconds(i, now);
        return x[i] + vx[i] * travel(t, drag[i]);
    }

    public double y(int i, double now) {
        float t = seconds(i, now);
        return y[i] + vy[i] * travel(t, drag[i]) - 0.5f * gravity[i] * t * t;
    }

    public double z(int i, double now) {
        float t = seconds(i, now);
        return z[i] + vz[i] * travel(t, drag[i]);
    }

    /** Current speed, for streaks along the path. */
    public float speedX(int i, double now) {
        return vx[i] * (float) Math.exp(-drag[i] * seconds(i, now));
    }

    public float speedY(int i, double now) {
        float t = seconds(i, now);
        return vy[i] * (float) Math.exp(-drag[i] * t) - gravity[i] * t;
    }

    public float speedZ(int i, double now) {
        return vz[i] * (float) Math.exp(-drag[i] * seconds(i, now));
    }

    private float seconds(int i, double now) {
        return (float) (Math.max(0.0, now - born[i]) / 1000.0);
    }

    public float size(int i) {
        return size[i];
    }

    public int kind(int i) {
        return kind[i];
    }

    public int color(int i) {
        return color[i];
    }

    public float seed(int i) {
        return seed[i];
    }

    public double born(int i) {
        return born[i];
    }
}
