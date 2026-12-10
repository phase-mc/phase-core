package dev.phasecore.hud;

import java.util.Arrays;

/**
 * Frame time history for the FPS widget. Recording is O(1) per frame; the 1% low and the average are
 * recomputed at most twice a second from a copy of the ring buffer.
 */
public final class FrameStats {
    private static final int CAPACITY = 2048;
    private static final long WINDOW_NANOS = 5_000_000_000L;
    private static final long RECOMPUTE_NANOS = 500_000_000L;

    private final long[] at = new long[CAPACITY];
    private final float[] ms = new float[CAPACITY];
    private final float[] scratch = new float[CAPACITY];
    private int head;
    private int size;
    private long last;
    private long computedAt;
    private float onePercentLow;
    private float averageMs;

    /** Records a frame that ended at {@code nanos}. */
    public void frame(long nanos) {
        if (last != 0) {
            float dt = (nanos - last) / 1_000_000f;
            if (dt > 0f && dt < 1000f) {
                at[head] = nanos;
                ms[head] = dt;
                head = (head + 1) % CAPACITY;
                size = Math.min(CAPACITY, size + 1);
            }
        }
        last = nanos;
    }

    /** Recomputes the summary if half a second has passed. */
    public void update(long nanos) {
        if (nanos - computedAt < RECOMPUTE_NANOS && computedAt != 0) {
            return;
        }
        computedAt = nanos;
        int n = 0;
        double sumRecent = 0;
        int recent = 0;
        for (int i = 0; i < size; i++) {
            int idx = (head - 1 - i + CAPACITY) % CAPACITY;
            long age = nanos - at[idx];
            if (age > WINDOW_NANOS) {
                break;
            }
            scratch[n++] = ms[idx];
            if (age <= 1_000_000_000L) {
                sumRecent += ms[idx];
                recent++;
            }
        }
        averageMs = recent > 0 ? (float) (sumRecent / recent) : 0f;
        if (n == 0) {
            onePercentLow = 0f;
            return;
        }
        Arrays.sort(scratch, 0, n);
        // the slowest 1% of frames, averaged, as frames per second
        int worst = Math.max(1, n / 100);
        double sum = 0;
        for (int i = n - worst; i < n; i++) {
            sum += scratch[i];
        }
        double worstMs = sum / worst;
        onePercentLow = worstMs > 0 ? (float) (1000.0 / worstMs) : 0f;
    }

    public float onePercentLow() {
        return onePercentLow;
    }

    public float averageFrameMs() {
        return averageMs;
    }
}
