package dev.phasecore.visual;

/** The arithmetic of motion blur, apart from the game. */
public final class BlurRules {
    /** Time in which a trail fades to about a third at full strength. */
    static final float FULL_FADE_MS = 60f;
    /** After a longer pause the frames before no longer belong to this picture. */
    static final float GAP_MS = 250f;

    private BlurRules() {
    }

    /** Whether the frames before are too old to be mixed in. */
    public static boolean stale(float frameMs) {
        return !(frameMs >= 0f && frameMs <= GAP_MS);
    }

    /**
     * Share of the frames before in the new one. It depends on the time between them, so the trail lasts equally long
     * at any frame rate.
     */
    public static float keep(float frameMs, float strength) {
        if (strength <= 0f || stale(frameMs)) {
            return 0f;
        }
        return (float) Math.exp(-frameMs / (FULL_FADE_MS * Math.min(1f, strength)));
    }
}
