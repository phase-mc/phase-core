package dev.phasecore.visual;

/**
 * How the first-person hand is coloured. Without a shader pack the hand and the held item can be tinted and see-through;
 * a shader pack draws hands in passes of its own where a see-through hand often breaks, so there only the tint stays.
 */
public final class HandLook {
    public enum Mode {
        /** The game's own hand. */
        OFF,
        /** Colour only, the hand stays solid. */
        TINT,
        /** Colour and transparency. */
        TINT_ALPHA
    }

    private HandLook() {
    }

    public static Mode mode(float tintStrength, float alpha, boolean shaderPack) {
        boolean tint = tintStrength > 0.001f;
        boolean see = alpha < 0.999f;
        if (see && !shaderPack) {
            return Mode.TINT_ALPHA;
        }
        return tint ? Mode.TINT : Mode.OFF;
    }

    /** Whether the inspector should say that only the tint works now. */
    public static boolean alphaHeldBack(float alpha, boolean shaderPack) {
        return shaderPack && alpha < 0.999f;
    }

    /** One channel (0..255) multiplied by the tint channel at the given strength. */
    public static int channel(int value, int tint, float strength) {
        float k = 1f + (tint / 255f - 1f) * Math.max(0f, Math.min(1f, strength));
        return Math.max(0, Math.min(255, Math.round(value * k)));
    }
}
