package dev.phasecore.config;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** One-time comfortable defaults: values, respect for manual choices and idempotency. */
class StartDefaultsTest {
    /** Game options as a map, starting from the vanilla defaults. */
    private static final class Opts implements StartDefaults.Options {
        final Map<String, Double> values = new HashMap<>();
        boolean rawSupported = true;
        int writes;

        Opts() {
            for (StartDefaults.Rule r : StartDefaults.RULES) {
                values.put(r.key(), r.vanilla());
            }
        }

        @Override
        public double get(String key) {
            return values.get(key);
        }

        @Override
        public void set(String key, double value) {
            values.put(key, value);
            writes++;
        }

        @Override
        public boolean supported(String key) {
            return !StartDefaults.RAW_INPUT.equals(key) || rawSupported;
        }
    }

    @Test
    void freshProfileGetsEveryPhaseDefault() {
        PhaseConfig c = new PhaseConfig();
        Opts o = new Opts();
        o.values.put(StartDefaults.RAW_INPUT, 0.0);
        o.values.put(StartDefaults.AUTO_JUMP, 1.0);
        StartDefaults.apply(c, true, o);
        assertTrue(c.startDefaultsApplied);
        assertEquals(1.0, o.get(StartDefaults.RAW_INPUT), "raw input on");
        assertEquals(0.0, o.get(StartDefaults.AUTO_JUMP), "auto-jump off");
        assertEquals(1.0, o.get(StartDefaults.BRIGHTNESS), "brightness 100 %");
        assertEquals(85.0, o.get(StartDefaults.FOV));
        assertEquals(0.30, o.get(StartDefaults.FOV_EFFECTS), 1e-9);
        assertEquals(0.15, o.get(StartDefaults.DAMAGE_TILT), 1e-9, "damage tilt 15 %");
        assertEquals(0.50, o.get(StartDefaults.DISTORTION), 1e-9);
        assertEquals(0.0, o.get(StartDefaults.VSYNC), "vsync off");
        assertEquals(StartDefaults.UNLIMITED_FPS, o.get(StartDefaults.MAX_FPS), "no frame limit");
        assertEquals(0.20, o.get(StartDefaults.MUSIC), 1e-9, "music 20 %");
    }

    @Test
    void secondRunChangesNothing() {
        PhaseConfig c = new PhaseConfig();
        Opts o = new Opts();
        StartDefaults.apply(c, true, o);
        o.values.put(StartDefaults.FOV, 70.0);
        o.values.put(StartDefaults.DAMAGE_TILT, 1.0);
        int writes = o.writes;
        List<String> again = StartDefaults.apply(c, true, o);
        assertTrue(again.isEmpty());
        assertEquals(writes, o.writes);
        assertEquals(70.0, o.get(StartDefaults.FOV), "a later manual value stays");
        assertEquals(1.0, o.get(StartDefaults.DAMAGE_TILT));
    }

    @Test
    void flagSurvivesSaveAndLoad() {
        PhaseConfig c = new PhaseConfig();
        StartDefaults.apply(c, true, new Opts());
        PhaseConfig read = ConfigIO.fromJson(ConfigIO.toJson(c));
        assertTrue(read.startDefaultsApplied);
        Opts o = new Opts();
        assertTrue(StartDefaults.apply(read, true, o).isEmpty());
        assertEquals(0, o.writes);
    }

    @Test
    void existingProfileKeepsManualChoices() {
        PhaseConfig c = new PhaseConfig();
        Opts o = new Opts();
        o.values.put(StartDefaults.FOV, 95.0);
        o.values.put(StartDefaults.BRIGHTNESS, 0.3);
        o.values.put(StartDefaults.RAW_INPUT, 0.0);
        List<String> changed = StartDefaults.apply(c, false, o);
        assertEquals(95.0, o.get(StartDefaults.FOV));
        assertEquals(0.3, o.get(StartDefaults.BRIGHTNESS));
        assertEquals(0.0, o.get(StartDefaults.RAW_INPUT), "raw input turned off by hand stays off");
        assertFalse(changed.contains(StartDefaults.FOV));
        assertEquals(0.15, o.get(StartDefaults.DAMAGE_TILT), 1e-9, "untouched vanilla values still get the default");
        assertEquals(0.20, o.get(StartDefaults.MUSIC), 1e-9);
        assertTrue(c.startDefaultsApplied);
    }

    @Test
    void unsupportedRawInputIsSkipped() {
        PhaseConfig c = new PhaseConfig();
        Opts o = new Opts();
        o.rawSupported = false;
        o.values.put(StartDefaults.RAW_INPUT, 0.0);
        List<String> changed = StartDefaults.apply(c, true, o);
        assertFalse(changed.contains(StartDefaults.RAW_INPUT));
        assertEquals(0.0, o.get(StartDefaults.RAW_INPUT));
    }

    @Test
    void phaseValuesAreTheAgreedOnes() {
        assertEquals(85, StartDefaults.phaseValue(StartDefaults.FOV));
        assertEquals(0.15, StartDefaults.phaseValue(StartDefaults.DAMAGE_TILT), 1e-9);
        assertEquals(0.30, StartDefaults.phaseValue(StartDefaults.FOV_EFFECTS), 1e-9);
        assertEquals(0.50, StartDefaults.phaseValue(StartDefaults.DISTORTION), 1e-9);
        assertEquals(0.20, StartDefaults.phaseValue(StartDefaults.MUSIC), 1e-9);
    }
}
