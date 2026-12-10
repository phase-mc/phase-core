package dev.phasecore.config;

/**
 * Widget position bound to an anchor, plus its scale.
 * ax/ay are anchors in [0, 1] (0 = left/top, 0.5 = center, 1 = right/bottom),
 * ox/oy are pixel offsets from the anchored point.
 * Resolved as x = round(ax * (screenWidth - width)) + ox, clamped to the screen.
 */
public final class HudPosition {
    public static final float MIN_SCALE = 0.5f;
    public static final float MAX_SCALE = 2.0f;

    public float ax;
    public float ay;
    public int ox;
    public int oy;
    public float scale = 1f;

    public HudPosition() {
    }

    public HudPosition(float ax, float ay, int ox, int oy) {
        this(ax, ay, ox, oy, 1f);
    }

    public HudPosition(float ax, float ay, int ox, int oy, float scale) {
        this.ax = ax;
        this.ay = ay;
        this.ox = ox;
        this.oy = oy;
        this.scale = clampScale(scale);
    }

    public HudPosition copy() {
        return new HudPosition(ax, ay, ox, oy, scale);
    }

    public HudPosition withScale(float newScale) {
        return new HudPosition(ax, ay, ox, oy, newScale);
    }

    void sanitize() {
        ax = clampAnchor(ax);
        ay = clampAnchor(ay);
        scale = clampScale(scale);
    }

    public int resolveX(int screenWidth, int width) {
        return clamp(Math.round(clampAnchor(ax) * (screenWidth - width)) + ox, screenWidth - width);
    }

    public int resolveY(int screenHeight, int height) {
        return clamp(Math.round(clampAnchor(ay) * (screenHeight - height)) + oy, screenHeight - height);
    }

    /** Anchors to the nearest screen third and stores offsets for the given absolute position. */
    public static HudPosition fromAbsolute(int x, int y, int width, int height, int screenWidth, int screenHeight, float scale) {
        float ax = anchorFor(x + width / 2f, screenWidth);
        float ay = anchorFor(y + height / 2f, screenHeight);
        int ox = x - Math.round(ax * (screenWidth - width));
        int oy = y - Math.round(ay * (screenHeight - height));
        return new HudPosition(ax, ay, ox, oy, scale);
    }

    public static HudPosition fromAbsolute(int x, int y, int width, int height, int screenWidth, int screenHeight) {
        return fromAbsolute(x, y, width, height, screenWidth, screenHeight, 1f);
    }

    public static float clampScale(float value) {
        if (Float.isNaN(value) || value <= 0f) {
            return 1f;
        }
        float v = Math.max(MIN_SCALE, Math.min(MAX_SCALE, value));
        return Math.round(v * 20f) / 20f;
    }

    private static float anchorFor(float center, int size) {
        if (size <= 0) {
            return 0f;
        }
        float t = center / size;
        if (t < 1f / 3f) {
            return 0f;
        }
        if (t > 2f / 3f) {
            return 1f;
        }
        return 0.5f;
    }

    private static float clampAnchor(float value) {
        if (Float.isNaN(value)) {
            return 0f;
        }
        return Math.max(0f, Math.min(1f, value));
    }

    private static int clamp(int value, int max) {
        return Math.max(0, Math.min(Math.max(0, max), value));
    }
}
