package dev.phasecore.os;

import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

class ClipboardImageTest {
    /** Rows go from the bottom up, pixels are blue-green-red, every row ends on four bytes. */
    @Test
    void bitmapMatchesTheWindowsLayout() {
        int[][] abgr = {{0xFF0000FF, 0xFF00FF00}, {0xFFFF0000, 0xFF030201}};
        byte[] dib = ClipboardImage.dib(2, 2, (x, y) -> abgr[y][x]);
        ByteBuffer head = ByteBuffer.wrap(dib).order(ByteOrder.LITTLE_ENDIAN);
        assertEquals(40, head.getInt());
        assertEquals(2, head.getInt());
        assertEquals(2, head.getInt());
        assertEquals(1, head.getShort());
        assertEquals(24, head.getShort());
        assertEquals(0, head.getInt());
        assertEquals(16, head.getInt());
        byte[] pixels = new byte[16];
        System.arraycopy(dib, 40, pixels, 0, 16);
        assertArrayEquals(new byte[]{(byte) 255, 0, 0, 3, 2, 1, 0, 0, 0, 0, (byte) 255, 0, (byte) 255, 0, 0, 0}, pixels);
    }
}
