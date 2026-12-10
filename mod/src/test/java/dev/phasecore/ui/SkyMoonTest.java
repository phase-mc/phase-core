package dev.phasecore.ui;

import dev.phasecore.ui.render.MoonPhase;
import dev.phasecore.ui.sky.SkyRenderer;
import dev.phasecore.ui.sky.SkyTheme;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The sky's moon: the mark's phase outside a world, the world's own phase in it; only the eclipse theme is dark. */
class SkyMoonTest {
    @Test
    void theLobbyMoonShowsTheMarksPhase() {
        assertEquals(MoonPhase.MARK, SkyRenderer.fullness(-1), 1e-6f);
        assertEquals(0.62f, SkyRenderer.fullness(-1), 1e-6f);
    }

    @Test
    void inAWorldTheMoonFollowsItsPhase() {
        for (int p = 0; p < 8; p++) {
            assertEquals(MoonPhase.fullness(p), SkyRenderer.fullness(p), 1e-6f, "phase " + p);
        }
        assertEquals(1f, SkyRenderer.fullness(0), 1e-6f);
        assertEquals(0f, SkyRenderer.fullness(4), 1e-6f);
    }

    @Test
    void onlyTheEclipseIsADarkDisc() {
        for (SkyTheme t : SkyTheme.values()) {
            assertEquals(t == SkyTheme.ECLIPSE, t.eclipse, t.id);
        }
    }
}
