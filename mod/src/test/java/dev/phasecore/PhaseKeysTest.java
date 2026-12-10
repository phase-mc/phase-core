package dev.phasecore;

import dev.phasecore.config.PhaseConfig;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** One-time first-launch defaults: Raw Input enablement is idempotent and never overrides manual choices. */
class PhaseKeysTest {
    @Test
    void rawInputEnablesOnceAndRespectsManualDisableAfterwards() {
        PhaseConfig config = new PhaseConfig();
        AtomicInteger enables = new AtomicInteger();
        AtomicInteger saves = new AtomicInteger();

        // First launch: supported and currently off -> enables once and marks flag
        assertTrue(PhaseKeys.applyInitialRawInput(config, true, false, enables::incrementAndGet, saves::incrementAndGet));
        assertTrue(config.rawInputInitialized);
        assertEquals(1, enables.get());
        assertEquals(1, saves.get());

        // Subsequent launch after user manually turned Raw Input off -> must NOT re-enable
        assertFalse(PhaseKeys.applyInitialRawInput(config, true, false, enables::incrementAndGet, saves::incrementAndGet));
        assertEquals(1, enables.get());
        assertEquals(1, saves.get());
    }

    @Test
    void rawInputSkipsEnableWhenAlreadyOnOrUnsupported() {
        PhaseConfig alreadyOn = new PhaseConfig();
        AtomicInteger enables = new AtomicInteger();
        AtomicInteger saves = new AtomicInteger();

        assertFalse(PhaseKeys.applyInitialRawInput(alreadyOn, true, true, enables::incrementAndGet, saves::incrementAndGet));
        assertTrue(alreadyOn.rawInputInitialized);
        assertEquals(0, enables.get());
        assertEquals(1, saves.get());

        PhaseConfig unsupported = new PhaseConfig();
        assertFalse(PhaseKeys.applyInitialRawInput(unsupported, false, false, enables::incrementAndGet, saves::incrementAndGet));
        assertTrue(unsupported.rawInputInitialized);
        assertEquals(0, enables.get());
        assertEquals(2, saves.get());
    }
}
