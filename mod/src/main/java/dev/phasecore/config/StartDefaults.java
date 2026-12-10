package dev.phasecore.config;

import java.util.ArrayList;
import java.util.List;

/**
 * One-time comfortable defaults, so the client feels set up from the first second.
 *
 * <p>Runs once per profile ({@link PhaseConfig#startDefaultsApplied}). On a fresh profile every value is set;
 * on a profile that already existed a value is only changed while it still has the vanilla default, so
 * nothing the player chose by hand is ever overwritten, then or on any later launch.
 */
public final class StartDefaults {
    /** Option values as numbers (booleans are 0/1); unsupported options are skipped. */
    public interface Options {
        double get(String key);

        void set(String key, double value);

        default boolean supported(String key) {
            return true;
        }
    }

    /** One option: its vanilla default and the Phase default. */
    public record Rule(String key, double vanilla, double phase) {
    }

    public static final String RAW_INPUT = "rawInput";
    public static final String AUTO_JUMP = "autoJump";
    public static final String BRIGHTNESS = "gamma";
    public static final String FOV = "fov";
    public static final String FOV_EFFECTS = "fovEffectScale";
    public static final String DAMAGE_TILT = "damageTiltStrength";
    public static final String DISTORTION = "distortionEffectScale";
    public static final String VSYNC = "vsync";
    public static final String MAX_FPS = "maxFps";
    public static final String MUSIC = "musicVolume";
    /** The frame limit value the game shows as unlimited. */
    public static final double UNLIMITED_FPS = 260;

    public static final List<Rule> RULES = List.of(
            new Rule(RAW_INPUT, 1, 1),
            new Rule(AUTO_JUMP, 0, 0),
            new Rule(BRIGHTNESS, 0.5, 1.0),
            new Rule(FOV, 70, 85),
            new Rule(FOV_EFFECTS, 1.0, 0.30),
            new Rule(DAMAGE_TILT, 1.0, 0.15),
            new Rule(DISTORTION, 1.0, 0.50),
            new Rule(VSYNC, 1, 0),
            new Rule(MAX_FPS, 120, UNLIMITED_FPS),
            new Rule(MUSIC, 1.0, 0.20)
    );

    private StartDefaults() {
    }

    /**
     * Applies the defaults once. Returns the keys that changed (empty when already applied).
     *
     * @param freshProfile true when Phase Core had no config for this profile before this launch
     */
    public static List<String> apply(PhaseConfig config, boolean freshProfile, Options options) {
        if (config == null || options == null || config.startDefaultsApplied) {
            return List.of();
        }
        config.startDefaultsApplied = true;
        List<String> changed = new ArrayList<>();
        for (Rule rule : RULES) {
            if (!options.supported(rule.key())) {
                continue;
            }
            double current = options.get(rule.key());
            boolean untouched = Math.abs(current - rule.vanilla()) < 1e-6;
            if ((freshProfile || untouched) && Math.abs(current - rule.phase()) >= 1e-6) {
                options.set(rule.key(), rule.phase());
                changed.add(rule.key());
            }
        }
        return changed;
    }

    public static double phaseValue(String key) {
        for (Rule rule : RULES) {
            if (rule.key().equals(key)) {
                return rule.phase();
            }
        }
        throw new IllegalArgumentException(key);
    }
}
