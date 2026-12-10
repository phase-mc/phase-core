package dev.phasecore.ui;

import dev.phasecore.ui.render.MoonPhase;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Geometry of the moon phase: the lit span per row, world phases and anti-aliased row profiles. */
class MoonPhaseTest {
    @Test
    void litSpanRunsFromTheTerminatorToTheLimb() {
        float s = 10f;
        assertEquals(s, MoonPhase.litFrom(s, 0f), 1e-6f);      // new moon: empty span
        assertEquals(0f, MoonPhase.litFrom(s, 0.5f), 1e-6f);   // half moon: the right half
        assertEquals(-s, MoonPhase.litFrom(s, 1f), 1e-6f);     // full moon: the whole chord
        assertEquals(5f, MoonPhase.litFrom(s, 0.25f), 1e-6f);
        assertEquals(s, MoonPhase.litFrom(s, -3f), 1e-6f);
        assertEquals(-s, MoonPhase.litFrom(s, 7f), 1e-6f);
        assertEquals(3f, MoonPhase.halfChord(5f, 4f), 1e-6f);
        assertEquals(0f, MoonPhase.halfChord(5f, 6f), 1e-6f);
    }

    @Test
    void worldPhasesMapToFullnessAndSide() {
        float[] full = {1f, 0.75f, 0.5f, 0.25f, 0f, 0.25f, 0.5f, 0.75f};
        for (int p = 0; p < 8; p++) {
            assertEquals(full[p], MoonPhase.fullness(p), 1e-6f, "phase " + p);
            assertEquals(p >= 1 && p <= 3, MoonPhase.waning(p), "phase " + p);
        }
        assertEquals(1f, MoonPhase.fullness(8), 1e-6f);
        assertEquals(0.75f, MoonPhase.fullness(-1), 1e-6f);
        assertTrue(MoonPhase.MARK > 0.5f && MoonPhase.MARK < 1f);
    }

    /** Area under the row profiles, by the trapezoid rule over each profile. */
    private static double litArea(float r, float f, float step) {
        float[] xs = new float[MoonPhase.MAX_POINTS];
        float[] as = new float[MoonPhase.MAX_POINTS];
        double area = 0;
        for (float y = -r - step; y < r + step; y += step) {
            int n = MoonPhase.row(r, y, y + step, f, step, xs, as);
            for (int i = 0; i + 1 < n; i++) {
                area += (xs[i + 1] - xs[i]) * (as[i] + as[i + 1]) / 2.0 * step;
            }
        }
        return area;
    }

    @Test
    void litAreaIsTheFullnessOfTheDisc() {
        float r = 24f;
        double disc = Math.PI * r * r;
        for (float f : new float[]{0.1f, 0.25f, 0.5f, 0.62f, 0.75f, 0.9f}) {
            double share = litArea(r, f, 0.5f) / disc;
            assertEquals(f, share, 0.02, "f " + f);
        }
        assertEquals(0.0, litArea(r, 0f, 0.5f), 1e-9);
    }

    @Test
    void rowProfilesAreSortedSmoothAndClosed() {
        float[] xs = new float[MoonPhase.MAX_POINTS];
        float[] as = new float[MoonPhase.MAX_POINTS];
        float r = 9f;
        for (float f = 0.05f; f < 1f; f += 0.05f) {
            for (float y = -r; y < r; y += 0.5f) {
                int n = MoonPhase.row(r, y, y + 0.5f, f, 0.5f, xs, as);
                for (int i = 0; i < n; i++) {
                    assertTrue(as[i] >= 0f && as[i] <= 1f, "alpha " + as[i]);
                    if (i > 0) {
                        assertTrue(xs[i] > xs[i - 1], "sorted at f " + f + " y " + y);
                    }
                }
                if (n > 0) {
                    assertEquals(0f, as[0], 1e-6f);
                    assertEquals(0f, as[n - 1], 1e-6f);
                    assertTrue(xs[n - 1] <= r + 0.5f, "inside the limb");
                }
            }
        }
        // at the equator of a half moon: a one-pixel ramp at the terminator (x = 0) and at the limb (x = r)
        int n = MoonPhase.row(r, -0.25f, 0.25f, 0.5f, 0.5f, xs, as);
        assertEquals(4, n);
        assertEquals(-0.25f, xs[0], 1e-3f);
        assertEquals(0.25f, xs[1], 1e-3f);
        assertEquals(1f, as[1], 1e-6f);
        assertEquals(r + 0.25f, xs[3], 1e-3f);
        // a young crescent is a faint thin line, never a solid bar
        n = MoonPhase.row(r, -0.25f, 0.25f, 0.01f, 0.5f, xs, as);
        float peak = 0f;
        for (int i = 0; i < n; i++) {
            peak = Math.max(peak, as[i]);
        }
        assertTrue(peak > 0f && peak < 1f, "peak " + peak);
        // rows outside the disc and the new moon draw nothing
        assertEquals(0, MoonPhase.row(r, r + 1f, r + 1.5f, 0.5f, 0.5f, xs, as));
        assertEquals(0, MoonPhase.row(r, -1f, -0.5f, 0f, 0.5f, xs, as));
        assertFalse(MoonPhase.row(r, -0.25f, 0.25f, 1f, 0.5f, xs, as) == 0);
    }

    @Test
    void rowsAboveAndBelowTheCentreMatch() {
        float[] xa = new float[MoonPhase.MAX_POINTS];
        float[] aa = new float[MoonPhase.MAX_POINTS];
        float[] xb = new float[MoonPhase.MAX_POINTS];
        float[] ab = new float[MoonPhase.MAX_POINTS];
        float r = 12f;
        for (float y = 0f; y < r; y += 0.5f) {
            int na = MoonPhase.row(r, y, y + 0.5f, 0.3f, 0.5f, xa, aa);
            int nb = MoonPhase.row(r, -y - 0.5f, -y, 0.3f, 0.5f, xb, ab);
            assertEquals(na, nb);
            for (int i = 0; i < na; i++) {
                assertEquals(xa[i], xb[i], 1e-4f);
                assertEquals(aa[i], ab[i], 1e-4f);
            }
        }
    }
}
