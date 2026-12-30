package dev.phasecore.clip;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;

/**
 * Turns a frame read from the graphics card into NV12, the layout video encoders take: a plane of brightness, then a
 * plane of colour at half the size. BT.709 with the limited range, as the clips say of themselves.
 */
public final class Nv12 {
    private final int width;
    private final int height;
    private final int[] upper;
    private final int[] lower;
    private final byte[] line;

    /** Both sides are even. */
    public Nv12(int width, int height) {
        if (width < 2 || height < 2 || (width | height) % 2 != 0) {
            throw new IllegalArgumentException("Not an even size: " + width + "x" + height);
        }
        this.width = width;
        this.height = height;
        upper = new int[width];
        lower = new int[width];
        line = new byte[width];
    }

    public static int size(int width, int height) {
        return width * height * 3 / 2;
    }

    /**
     * @param pixels four bytes a pixel, the bottom row first
     * @param bgra   whether blue is the first byte; red otherwise
     */
    public void convert(ByteBuffer pixels, boolean bgra, ByteBuffer out) {
        IntBuffer in = pixels.duplicate().clear().order(ByteOrder.LITTLE_ENDIAN).asIntBuffer();
        int red = bgra ? 16 : 0;
        int blue = 16 - red;
        for (int y = 0; y < height; y += 2) {
            in.get((height - 1 - y) * width, upper);
            in.get((height - 2 - y) * width, lower);
            out.put(y * width, brightness(upper, red, blue));
            out.put((y + 1) * width, brightness(lower, red, blue));
            out.put((height + y / 2) * width, colour(red, blue));
        }
    }

    private byte[] brightness(int[] row, int red, int blue) {
        for (int x = 0; x < row.length; x++) {
            int p = row[x];
            line[x] = (byte) (47 * (p >> red & 255) + 157 * (p >> 8 & 255) + 16 * (p >> blue & 255) + (16 << 8) + 128 >> 8);
        }
        return line;
    }

    /** One pair of colour values for each two by two pixels. */
    private byte[] colour(int red, int blue) {
        for (int x = 0; x < width; x += 2) {
            int a = upper[x];
            int b = upper[x + 1];
            int c = lower[x];
            int d = lower[x + 1];
            int r = (a >> red & 255) + (b >> red & 255) + (c >> red & 255) + (d >> red & 255);
            int g = (a >> 8 & 255) + (b >> 8 & 255) + (c >> 8 & 255) + (d >> 8 & 255);
            int l = (a >> blue & 255) + (b >> blue & 255) + (c >> blue & 255) + (d >> blue & 255);
            line[x] = (byte) (-26 * r - 86 * g + 112 * l + (128 << 10) + 512 >> 10);
            line[x + 1] = (byte) (112 * r - 102 * g - 10 * l + (128 << 10) + 512 >> 10);
        }
        return line;
    }
}
