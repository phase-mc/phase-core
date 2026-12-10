package dev.phasecore.ui.core;

/** Timing curves. The house curve is cubic-bezier(0.16, 1, 0.3, 1), sampled into a table once. */
public final class Easing {
    private static final int TABLE = 256;
    private static final float[] HOUSE = sampleTable(0.16f, 1f, 0.3f, 1f);

    private Easing() {
    }

    /** cubic-bezier(0.16, 1, 0.3, 1): fast start, long soft landing. */
    public static float house(float t) {
        t = clamp01(t);
        float f = t * (TABLE - 1);
        int i = (int) f;
        if (i >= TABLE - 1) {
            return 1f;
        }
        float frac = f - i;
        return HOUSE[i] + (HOUSE[i + 1] - HOUSE[i]) * frac;
    }

    public static float outCubic(float t) {
        t = clamp01(t);
        float u = 1f - t;
        return 1f - u * u * u;
    }

    public static float clamp01(float t) {
        return t < 0f ? 0f : (t > 1f ? 1f : t);
    }

    /** Exact cubic-bezier evaluation by bisection on x(t); used to build the table and by tests. */
    public static float bezier(float x1, float y1, float x2, float y2, float x) {
        if (x <= 0f) {
            return 0f;
        }
        if (x >= 1f) {
            return 1f;
        }
        float lo = 0f;
        float hi = 1f;
        float t = x;
        for (int i = 0; i < 32; i++) {
            t = (lo + hi) * 0.5f;
            float cx = sample(t, x1, x2);
            if (Math.abs(cx - x) < 1e-6f) {
                break;
            }
            if (cx < x) {
                lo = t;
            } else {
                hi = t;
            }
        }
        return sample(t, y1, y2);
    }

    private static float sample(float t, float a, float b) {
        float u = 1f - t;
        return 3f * u * u * t * a + 3f * u * t * t * b + t * t * t;
    }

    private static float[] sampleTable(float x1, float y1, float x2, float y2) {
        float[] table = new float[TABLE];
        for (int i = 0; i < TABLE; i++) {
            table[i] = bezier(x1, y1, x2, y2, i / (float) (TABLE - 1));
        }
        return table;
    }
}
