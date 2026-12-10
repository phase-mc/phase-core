package dev.phasecore.hud;

/** Clicks per second over a sliding one-second window, kept in a small ring buffer. */
public final class ClickCounter {
    private static final int CAPACITY = 64;
    private static final long WINDOW_MS = 1000L;

    private final long[] times = new long[CAPACITY];
    private int head;
    private int size;

    public synchronized void click(long nowMs) {
        times[head] = nowMs;
        head = (head + 1) % CAPACITY;
        size = Math.min(CAPACITY, size + 1);
    }

    public synchronized int cps(long nowMs) {
        int count = 0;
        for (int i = 0; i < size; i++) {
            int idx = (head - 1 - i + CAPACITY) % CAPACITY;
            if (nowMs - times[idx] >= WINDOW_MS) {
                break;
            }
            count++;
        }
        return count;
    }

    public synchronized void reset() {
        size = 0;
        head = 0;
    }
}
