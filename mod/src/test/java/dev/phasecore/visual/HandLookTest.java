package dev.phasecore.visual;

import dev.phasecore.visual.HandLook.Mode;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** With a shader pack the hand keeps only its tint; without one it can be see-through too. */
class HandLookTest {
    @Test
    void withoutShadersTintAndTransparencyWork() {
        assertEquals(Mode.OFF, HandLook.mode(0f, 1f, false), "nothing asked, the game's own hand");
        assertEquals(Mode.TINT, HandLook.mode(0.4f, 1f, false));
        assertEquals(Mode.TINT_ALPHA, HandLook.mode(0.4f, 0.5f, false));
        assertEquals(Mode.TINT_ALPHA, HandLook.mode(0f, 0.5f, false), "transparency alone");
    }

    @Test
    void aShaderPackFallsBackToTheTint() {
        assertEquals(Mode.TINT, HandLook.mode(0.4f, 0.5f, true), "transparency is dropped, the tint stays");
        assertEquals(Mode.OFF, HandLook.mode(0f, 0.5f, true), "nothing is left to draw differently");
        assertEquals(Mode.TINT, HandLook.mode(1f, 1f, true));
        assertTrue(HandLook.alphaHeldBack(0.5f, true), "the inspector says so");
        assertFalse(HandLook.alphaHeldBack(1f, true));
        assertFalse(HandLook.alphaHeldBack(0.5f, false));
    }

    @Test
    void theTintMultipliesTheColour() {
        assertEquals(200, HandLook.channel(200, 0, 0f), "no strength, no change");
        assertEquals(0, HandLook.channel(200, 0, 1f));
        assertEquals(100, HandLook.channel(200, 0, 0.5f));
        assertEquals(200, HandLook.channel(200, 255, 1f), "a white tint keeps the colour");
        assertEquals(255, HandLook.channel(255, 255, 3f), "strength is capped");
    }
}
