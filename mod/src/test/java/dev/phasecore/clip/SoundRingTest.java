package dev.phasecore.clip;

import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SoundRingTest {
    /** Frames marked with one byte each. */
    private static byte[] sound(int... marks) {
        byte[] out = new byte[marks.length * SoundRing.FRAME];
        for (int i = 0; i < marks.length; i++) {
            Arrays.fill(out, i * SoundRing.FRAME, (i + 1) * SoundRing.FRAME, (byte) marks[i]);
        }
        return out;
    }

    @Test
    void keepsTheNewestAndForgetsTheRest() {
        SoundRing ring = new SoundRing(4, 0);
        assertTrue(ring.empty());
        ring.write(100, sound(1, 2, 3), 3);
        ring.write(103, sound(4, 5, 6), 3);
        assertFalse(ring.empty());
        assertArrayEquals(sound(0, 0, 3, 4, 5, 6, 0), ring.read(100, 7));
    }

    @Test
    void aPauseIsSilence() {
        SoundRing ring = new SoundRing(8, 0);
        ring.write(0, sound(9, 9, 9, 9, 9, 9, 9, 9), 8);
        ring.write(10, sound(1), 1);
        assertArrayEquals(sound(9, 9, 9, 0, 0, 1), ring.read(5, 6));
        ring.write(500, sound(2), 1);
        assertArrayEquals(sound(0, 0, 2), ring.read(498, 3));
    }

    @Test
    void aTremblingClockDoesNotTearTheSound() {
        SoundRing ring = new SoundRing(16, 2);
        ring.write(0, sound(1, 2), 2);
        ring.write(4, sound(3, 4), 2);
        ring.write(3, sound(5, 6), 2);
        assertArrayEquals(sound(1, 2, 3, 4, 5, 6), ring.read(0, 6));
    }

    @Test
    void whatWasHeardAlreadyIsNotOverwritten() {
        SoundRing ring = new SoundRing(16, 0);
        ring.write(0, sound(1, 2, 3, 4), 4);
        ring.write(2, sound(7, 8, 9), 3);
        assertArrayEquals(sound(1, 2, 3, 4, 9), ring.read(0, 5));
        ring.write(0, sound(7), 1);
        assertArrayEquals(sound(1, 2, 3, 4, 9), ring.read(0, 5));
    }

    @Test
    void silentAndLongPackets() {
        SoundRing ring = new SoundRing(3, 0);
        ring.write(0, sound(1, 2, 3, 4, 5), 5);
        assertArrayEquals(sound(0, 0, 3, 4, 5), ring.read(0, 5));
        ring.write(5, null, 1);
        assertArrayEquals(sound(4, 5, 0), ring.read(3, 3));
    }
}
