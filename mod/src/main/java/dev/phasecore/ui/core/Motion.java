package dev.phasecore.ui.core;

/**
 * The one shared clock for every animation in the client. {@link #frame()} is called once at the
 * start of every game frame; animations read the cached time so a frame is consistent.
 */
public final class Motion {
    private static long nowNanos = System.nanoTime();
    private static long lastFrame = nowNanos;
    private static float frameSeconds = 1f / 60f;
    private static boolean reduced;
    private static boolean instant;

    private Motion() {
    }

    public static void frame() {
        long t = System.nanoTime();
        if (t == nowNanos) {
            return;
        }
        frameSeconds = Math.min(0.1f, Math.max(0f, (t - lastFrame) / 1_000_000_000f));
        lastFrame = t;
        nowNanos = t;
    }

    /** Milliseconds on the shared clock. */
    public static double millis() {
        return nowNanos / 1_000_000.0;
    }

    public static float seconds() {
        return (float) ((nowNanos / 1_000_000L) % 86_400_000L / 1000.0);
    }

    public static float frameSeconds() {
        return frameSeconds;
    }

    /** "Less motion": slides, zooms and drifting stars stop, colour fades stay. */
    public static boolean reduced() {
        return reduced;
    }

    public static void setReduced(boolean value) {
        reduced = value;
    }

    /** "Fast screens" module: every transition finishes instantly. */
    public static boolean instant() {
        return instant;
    }

    public static void setInstant(boolean value) {
        instant = value;
    }

    /** For tests: moves the clock forward without touching the system timer. */
    public static void advanceForTest(long nanos) {
        nowNanos += nanos;
        lastFrame = nowNanos;
    }
}
