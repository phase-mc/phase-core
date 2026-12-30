package dev.phasecore.clip;

import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class Nv12Test {
    private static int[] one(int rgb, boolean bgra) {
        ByteBuffer in = ByteBuffer.allocateDirect(16).order(ByteOrder.LITTLE_ENDIAN);
        int pixel = bgra ? rgb : (rgb & 0xff) << 16 | rgb & 0xff00 | rgb >> 16;
        for (int i = 0; i < 4; i++) {
            in.putInt(pixel);
        }
        ByteBuffer out = ByteBuffer.allocateDirect(Nv12.size(2, 2));
        new Nv12(2, 2).convert(in, bgra, out);
        return new int[]{out.get(0) & 255, out.get(4) & 255, out.get(5) & 255};
    }

    private static void near(int y, int u, int v, int[] got) {
        assertEquals(y, got[0], 1.0, "brightness");
        assertEquals(u, got[1], 1.0, "blue difference");
        assertEquals(v, got[2], 1.0, "red difference");
    }

    /** Reference values of BT.709 with the limited range. */
    @Test
    void coloursFollowTheStandard() {
        for (boolean bgra : new boolean[]{true, false}) {
            near(16, 128, 128, one(0x000000, bgra));
            near(235, 128, 128, one(0xffffff, bgra));
            near(126, 128, 128, one(0x808080, bgra));
            near(63, 102, 240, one(0xff0000, bgra));
            near(173, 42, 26, one(0x00ff00, bgra));
            near(32, 240, 118, one(0x0000ff, bgra));
        }
    }

    @Test
    void theBottomRowComesLast() {
        ByteBuffer in = ByteBuffer.allocateDirect(2 * 4 * 4).order(ByteOrder.LITTLE_ENDIAN);
        for (int row = 0; row < 4; row++) {
            int grey = row * 80;
            in.putInt(grey * 0x10101).putInt(grey * 0x10101);
        }
        ByteBuffer out = ByteBuffer.allocateDirect(Nv12.size(2, 4));
        new Nv12(2, 4).convert(in, true, out);
        assertEquals(16, out.get(6) & 255);
        assertEquals(222, out.get(0) & 255, 1.0);
        assertEquals(128, out.get(8) & 255);
    }

    @Test
    void oddSidesAreRefused() {
        assertThrows(IllegalArgumentException.class, () -> new Nv12(3, 2));
        assertThrows(IllegalArgumentException.class, () -> new Nv12(2, 5));
    }
}
