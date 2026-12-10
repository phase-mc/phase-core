package dev.phasecore.visual;

import com.google.gson.JsonPrimitive;
import dev.phasecore.module.impl.SimpleModules;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WorldVisualsTest {
    @Test
    void hitCountsOnlyWhenTheDamageIsReal() {
        assertTrue(HitEffects.confirmed(0, 10, false));
        assertTrue(HitEffects.confirmed(3, 10, false), "a new hit restarts the timer");
        assertFalse(HitEffects.confirmed(7, 6, false), "the timer of an older hit runs down");
        assertFalse(HitEffects.confirmed(0, 0, false), "a blocked hit changes nothing");
        assertTrue(HitEffects.confirmed(5, 4, true));
    }

    @Test
    void targetCardShowsOnlyWhatThePlayerSees() {
        assertTrue(TargetHud.mayShow(64, false, false));
        assertFalse(TargetHud.mayShow(64.1, false, false), "eight blocks at most");
        assertFalse(TargetHud.mayShow(4, true, false), "invisible");
        assertFalse(TargetHud.mayShow(4, false, true), "spectator");
    }

    @Test
    void healthIsCountedInHalves() {
        assertEquals("20", TargetHud.number(TargetHud.halves(20f)));
        assertEquals("17.5", TargetHud.number(TargetHud.halves(17.3f)));
        assertEquals("0.5", TargetHud.number(TargetHud.halves(0.02f)), "a living target never shows zero");
        assertEquals("0", TargetHud.number(TargetHud.halves(0f)));
        assertEquals("0", TargetHud.number(TargetHud.halves(-3f)));
    }

    @Test
    void unusualNamesUseTheFontOfTheGame() {
        assertTrue(TargetHud.ownFace("Player_507"));
        assertTrue(TargetHud.ownFace("Житель Ёж"));
        assertFalse(TargetHud.ownFace("☠ Boss"));
        assertFalse(TargetHud.ownFace("中"));
    }

    @Test
    void outlineBuffersGrowAndKeepTheirNumbers() {
        float[] a = new float[6];
        assertSame(a, BlockOverlay.put(a, 0, 1, 2, 3, 4, 5, 6));
        float[] b = BlockOverlay.put(a, 1, 7, 8, 9, 10, 11, 12);
        assertArrayEquals(new float[]{1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12}, b);
    }

    @Test
    void atmosphereChangesOnlyWhatIsAsked() {
        SimpleModules.Atmosphere a = new SimpleModules.Atmosphere();
        assertEquals(24000L * 3 + 6000L, a.timeOfDay(24000L * 3 + 500L), "the day count stays");
        assertEquals(0.4f, a.rain(0.4f));
        a.time.load(new JsonPrimitive("server"));
        assertEquals(1234L, a.timeOfDay(1234L));
        a.weather.load(new JsonPrimitive("clear"));
        assertEquals(0f, a.rain(1f));
        assertEquals(0f, a.thunder(1f));
        a.weather.load(new JsonPrimitive("snow"));
        assertTrue(a.snow());
        assertEquals(1f, a.rain(0f));
        assertEquals(0f, a.thunder(1f));
        a.weather.load(new JsonPrimitive("thunder"));
        assertEquals(1f, a.thunder(0f));
        assertFalse(a.snow());
    }

    @Test
    void secondHandFollowsTheFirstUntilItHasItsOwnPlace() {
        ViewModel hands = new ViewModel();
        hands.main.x.set(0.25f);
        assertSame(hands.main, hands.placement(false));
        hands.off.copy(hands.main);
        hands.mirror.set(false);
        hands.main.x.set(0f);
        assertEquals(0.25f, hands.placement(false).x.value(), 1e-3f);
        hands.off.reset();
        assertEquals(0f, hands.placement(false).x.value());
    }
}
