package dev.phasecore.module.impl.hud;

/** Speed over the last half second, so the number stays readable. A jump of a teleport is not a speed. */
final class SpeedMeter {
    private static final int SIZE = 11;
    private static final double TICKS_PER_SECOND = 20;
    /** Blocks in one tick; wings with rockets stay well under it. */
    private static final double TELEPORT = 10;

    private final int[] ticks = new int[SIZE];
    private final double[] xs = new double[SIZE];
    private final double[] ys = new double[SIZE];
    private final double[] zs = new double[SIZE];
    private int next;
    private int count;

    void clear() {
        next = 0;
        count = 0;
    }

    void at(int tick, double x, double y, double z) {
        if (count > 0) {
            int last = (next + SIZE - 1) % SIZE;
            int passed = tick - ticks[last];
            if (passed <= 0 || length(x - xs[last], y - ys[last], z - zs[last]) > TELEPORT * passed) {
                clear();
            }
        }
        ticks[next] = tick;
        xs[next] = x;
        ys[next] = y;
        zs[next] = z;
        next = (next + 1) % SIZE;
        count = Math.min(SIZE, count + 1);
    }

    /** Blocks per second along the ground, or in every direction. */
    double speed(boolean vertical) {
        if (count < 2) {
            return 0;
        }
        int last = (next + SIZE - 1) % SIZE;
        int first = (next + SIZE - count) % SIZE;
        double way = length(xs[last] - xs[first], vertical ? ys[last] - ys[first] : 0, zs[last] - zs[first]);
        return way * TICKS_PER_SECOND / (ticks[last] - ticks[first]);
    }

    private static double length(double x, double y, double z) {
        return Math.sqrt(x * x + y * y + z * z);
    }
}
