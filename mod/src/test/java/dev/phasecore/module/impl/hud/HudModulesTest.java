package dev.phasecore.module.impl.hud;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HudModulesTest {
    @Test
    void cooldownLengthComesFromItsProgress() {
        assertEquals(20, CooldownsModule.total(1f, 0.95f, 1));
        assertEquals(100, CooldownsModule.total(0.5f, 0.48f, 2));
        assertEquals(0, CooldownsModule.total(0.5f, 0.5f, 1), "a frozen game says nothing");
        assertEquals(0, CooldownsModule.total(0.5f, 0.9f, 1));
        assertEquals(0, CooldownsModule.total(1f, 0.9f, 0));
    }

    @Test
    void secondsAreShort() {
        assertEquals("0.1", CooldownsModule.seconds(1));
        assertEquals("9.9", CooldownsModule.seconds(99));
        assertEquals("10", CooldownsModule.seconds(100));
        assertEquals("11", CooldownsModule.seconds(101));
    }

    @Test
    void wayToTheLastDeathIsMeasuredOnTheMap() {
        assertEquals(5, CoordinatesModule.distance(0, 0, 3, -4));
        assertEquals(0, CoordinatesModule.distance(7, 7, 7, 7));
        assertEquals(60_000_000, CoordinatesModule.distance(-30_000_000, 0, 30_000_000, 0));
    }

    @Test
    void directionAndBiomeHaveTheirOwnGap() {
        float numbersBottom = 4.5f + 7f;
        float subCap = 7f * 0.8f;
        assertTrue(CoordinatesModule.lineY(0) - numbersBottom >= 5f, "the first line stands clear of the numbers");
        for (int i = 1; i < 3; i++) {
            float gap = CoordinatesModule.lineY(i) - (CoordinatesModule.lineY(i - 1) + subCap);
            assertTrue(gap >= 5f, "line " + i + " gap " + gap);
        }
        assertEquals(16f, CoordinatesModule.height(0), 1e-6f);
        assertEquals(CoordinatesModule.lineY(1) + subCap + 4.5f, CoordinatesModule.height(2), 1e-5f);
    }
}
