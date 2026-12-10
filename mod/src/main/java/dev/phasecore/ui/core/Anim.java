package dev.phasecore.ui.core;

/**
 * A float that eases towards its target on real frame time (not ticks).
 * Movement animations stop under reduced motion; fades keep running. Both finish at once with "fast screens".
 */
public final class Anim {
    public enum Kind { MOVE, FADE, HUD }

    private final Kind kind;
    private final float durationMs;
    private float from;
    private float to;
    private double startMs;
    private boolean linear;

    private Anim(float value, float durationMs, Kind kind) {
        this.from = value;
        this.to = value;
        this.durationMs = durationMs;
        this.kind = kind;
        this.startMs = -1e12;
    }

    /** Base transition, 200 ms. */
    public static Anim fade(float value) {
        return new Anim(value, 200f, Kind.FADE);
    }

    public static Anim fade(float value, float ms) {
        return new Anim(value, ms, Kind.FADE);
    }

    public static Anim move(float value, float ms) {
        return new Anim(value, ms, Kind.MOVE);
    }

    /** HUD feedback (key presses): never skipped by "fast screens" or reduced motion. */
    public static Anim hud(float value, float ms) {
        return new Anim(value, ms, Kind.HUD);
    }

    public Anim linear() {
        this.linear = true;
        return this;
    }

    public void set(float target) {
        if (target == to) {
            return;
        }
        from = get();
        to = target;
        startMs = Motion.millis();
    }

    public void set(boolean on) {
        set(on ? 1f : 0f);
    }

    public void snap(float value) {
        from = value;
        to = value;
        startMs = -1e12;
    }

    public float target() {
        return to;
    }

    public float progress() {
        if (durationMs <= 0f || kind != Kind.HUD && (Motion.instant() || kind == Kind.MOVE && Motion.reduced())) {
            return 1f;
        }
        return Easing.clamp01((float) ((Motion.millis() - startMs) / durationMs));
    }

    public float get() {
        float p = progress();
        if (p >= 1f) {
            return to;
        }
        float e = linear ? p : Easing.house(p);
        return from + (to - from) * e;
    }

    public boolean running() {
        return progress() < 1f;
    }
}
