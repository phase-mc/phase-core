package dev.phasecore.visual;

/**
 * Points of one trail in a fixed ring: the newest overwrites the oldest, nothing is allocated after the start. A point
 * is taken only when the owner moved far enough from the last one, so a player who stands still leaves no new points
 * and the old ones run out by age.
 */
public final class TrailBuffer {
    private final int capacity;
    private final double[] x;
    private final double[] y;
    private final double[] z;
    private final double[] time;
    /** Index of the newest point. */
    private int head = -1;
    private int size;

    public TrailBuffer(int capacity) {
        this.capacity = Math.max(2, capacity);
        x = new double[this.capacity];
        y = new double[this.capacity];
        z = new double[this.capacity];
        time = new double[this.capacity];
    }

    public int capacity() {
        return capacity;
    }

    public int size() {
        return size;
    }

    public void clear() {
        head = -1;
        size = 0;
    }

    /**
     * Adds a point unless it lies within {@code minStep} blocks of the newest one.
     *
     * @return whether the point was taken
     */
    public boolean push(double px, double py, double pz, double now, double minStep) {
        if (size > 0) {
            double dx = px - x[head];
            double dy = py - y[head];
            double dz = pz - z[head];
            if (dx * dx + dy * dy + dz * dz < minStep * minStep) {
                return false;
            }
        }
        head = (head + 1) % capacity;
        x[head] = px;
        y[head] = py;
        z[head] = pz;
        time[head] = now;
        size = Math.min(capacity, size + 1);
        return true;
    }

    /** Forgets points older than {@code life} milliseconds. */
    public void prune(double now, double life) {
        while (size > 0 && now - time(size - 1) > life) {
            size--;
        }
    }

    private int slot(int age) {
        return Math.floorMod(head - age, capacity);
    }

    /** Point {@code i}, counted from the newest (0) to the oldest ({@code size() - 1}). */
    public double x(int i) {
        return x[slot(i)];
    }

    public double y(int i) {
        return y[slot(i)];
    }

    public double z(int i) {
        return z[slot(i)];
    }

    public double time(int i) {
        return time[slot(i)];
    }
}
