package dev.phasecore.visual;

import dev.phasecore.visual.FogRules.Fog;
import dev.phasecore.visual.FogRules.Medium;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** «Туман и свет» never touches the fogs that protect the player. */
class FogRulesTest {
    @Test
    void protectiveFogsAreNeverTouched() {
        for (Fog fog : new Fog[]{Fog.LAVA, Fog.POWDER_SNOW, Fog.BLINDNESS, Fog.DARKNESS}) {
            assertTrue(FogRules.protective(fog), fog.name());
            for (boolean water : new boolean[]{false, true}) {
                assertFalse(FogRules.distance(fog, water), fog + " distance, water allowed " + water);
                assertFalse(FogRules.color(fog, water), fog + " colour, water allowed " + water);
            }
        }
    }

    @Test
    void waterOnlyWhenThePlayerAllowsIt() {
        assertFalse(FogRules.protective(Fog.WATER));
        assertFalse(FogRules.distance(Fog.WATER, false));
        assertFalse(FogRules.color(Fog.WATER, false));
        assertTrue(FogRules.distance(Fog.WATER, true));
        assertTrue(FogRules.color(Fog.WATER, true));
    }

    @Test
    void openAirAndThickFogMoveTheSkyOnlyTakesTheColour() {
        assertTrue(FogRules.distance(Fog.AIR, false));
        assertTrue(FogRules.distance(Fog.THICK, false));
        assertFalse(FogRules.distance(Fog.SKY, true), "the horizon keeps its own fog");
        assertTrue(FogRules.color(Fog.SKY, false));
    }

    @Test
    void theGamesOrderDecides() {
        assertEquals(Fog.LAVA, FogRules.classify(Medium.LAVA, true, true, false, true), "lava before the effects");
        assertEquals(Fog.POWDER_SNOW, FogRules.classify(Medium.POWDER_SNOW, true, false, false, false));
        assertEquals(Fog.BLINDNESS, FogRules.classify(Medium.WATER, true, false, false, false), "blind under water stays blind");
        assertEquals(Fog.DARKNESS, FogRules.classify(Medium.AIR, false, true, true, true));
        assertEquals(Fog.WATER, FogRules.classify(Medium.WATER, false, false, false, true));
        assertEquals(Fog.THICK, FogRules.classify(Medium.AIR, false, false, false, true));
        assertEquals(Fog.SKY, FogRules.classify(Medium.AIR, false, false, true, false));
        assertEquals(Fog.AIR, FogRules.classify(Medium.AIR, false, false, false, false));
    }

    @Test
    void theLightWaitsForBlindnessAndDarkness() {
        assertTrue(FogRules.lightAllowed(false, false));
        assertFalse(FogRules.lightAllowed(true, false));
        assertFalse(FogRules.lightAllowed(false, true));
        assertEquals(0.5, FogRules.gamma(0.5, 0f), 1e-9, "no lift, the player's own gamma");
        assertEquals(1.5, FogRules.gamma(0.5, 0.25f), 1e-9);
        assertEquals(4.5, FogRules.gamma(0.5, 3f), 1e-9, "the lift is capped");
    }
}
