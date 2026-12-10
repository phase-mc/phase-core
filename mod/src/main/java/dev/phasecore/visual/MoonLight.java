package dev.phasecore.visual;

import dev.phasecore.ui.core.Colors;

/**
 * The one light of the effects in the world: a fixed low "sun" from the side, so every shape has a lit side, a night
 * side and a soft terminator between them, like the moon. No game classes, so the shading is tested.
 */
public final class MoonLight {
    /** Direction towards the light, unit length: from the south-east and a little above the horizon. */
    public static final float SUN_X;
    public static final float SUN_Y;
    public static final float SUN_Z;

    static {
        float x = 0.62f;
        float y = 0.55f;
        float z = 0.56f;
        float len = (float) Math.sqrt(x * x + y * y + z * z);
        SUN_X = x / len;
        SUN_Y = y / len;
        SUN_Z = z / len;
    }

    private MoonLight() {
    }

    /** Light on a surface with this unit normal: 0 on the night side, 1 on the lit side, a narrow soft terminator. */
    public static float lit(float nx, float ny, float nz) {
        return terminator(nx * SUN_X + ny * SUN_Y + nz * SUN_Z);
    }

    /** Smooth step of the cosine to the light across a band of about twenty degrees around the terminator. */
    public static float terminator(float cos) {
        float t = (cos + 0.12f) / 0.36f;
        t = t < 0f ? 0f : t > 1f ? 1f : t;
        return t * t * (3f - 2f * t);
    }

    /** How close a point is to the terminator itself, 0..1, for a warm edge there. */
    public static float edge(float lit) {
        return 1f - Math.abs(2f * lit - 1f);
    }

    /** Angle of the light around the vertical axis in the XZ plane (atan2 of z over x). */
    public static float azimuth() {
        return (float) Math.atan2(SUN_Z, SUN_X);
    }

    /** The accent seen from its night side to its lit side, with a warm bone touch at the terminator. */
    public static int shade(int accent, float lit) {
        int night = Colors.lerp(accent, Colors.NIGHT, 0.62f);
        int day = Colors.lerp(accent, Colors.MOONLIGHT, 0.18f);
        int c = Colors.lerp(night, day, lit);
        return Colors.lerp(c, Colors.MOONLIGHT, 0.22f * edge(lit));
    }
}
