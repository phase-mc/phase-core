package dev.phasecore.visual;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The motes around the player: never more than 64, a steady stream, and a clock that stands during a pause. */
class AmbientFieldTest {
    @Test
    void neverMoreThanSixtyFour() {
        AmbientField field = new AmbientField();
        assertEquals(64, AmbientField.MAX);
        assertEquals(64, field.pool.capacity());
        int most = 0;
        for (int frame = 0; frame < 600; frame++) {
            field.advance(1f / 60f, false);
            int n = field.due(1f / 60f, 500, 0.5f);
            for (int i = 0; i < n; i++) {
                field.pool.spawn(field.now(), 0, 0, 0, 0, 0, 0, 0, 0, 30_000f, 0.03f, 0, 0xFFFFFFFF, 0f);
            }
            most = Math.max(most, field.pool.live(field.now()));
        }
        assertEquals(64, most, "the field fills up to its limit and stops there");
        assertEquals(0, field.due(1f, 64, 0.5f), "a full field spawns nothing");
    }

    @Test
    void densityMapsToTheLimit() {
        assertEquals(0, AmbientField.wanted(0f));
        assertEquals(32, AmbientField.wanted(0.5f));
        assertEquals(64, AmbientField.wanted(1f));
        assertEquals(64, AmbientField.wanted(7f));
    }

    @Test
    void aSteadyStreamNotABurst() {
        AmbientField field = new AmbientField();
        int first = field.due(1f / 60f, 60, 6f);
        assertTrue(first <= 1, "one frame spawns at most a mote or so");
        int total = first;
        for (int i = 0; i < 59; i++) {
            total += field.due(1f / 60f, 60, 6f);
        }
        assertEquals(10, total, 1, "60 motes living 6 s: about ten a second");
    }

    @Test
    void theClockStandsWhilePaused() {
        AmbientField field = new AmbientField();
        field.advance(0.1f, false);
        assertEquals(100.0, field.now(), 1e-3);
        field.advance(0.1f, true);
        assertEquals(100.0, field.now(), 1e-3, "paused: no motion, no ageing");
        field.advance(5f, false);
        assertEquals(350.0, field.now(), 1e-3, "a long hitch counts as a quarter second at most");
    }
}
