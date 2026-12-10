package dev.phasecore.skin;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Optional;

/** Reads the size from a PNG header before decoding, so oversized images are refused cheaply. */
public final class PngInfo {
    private static final byte[] SIGNATURE = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'};

    public final int width;
    public final int height;

    private PngInfo(int width, int height) {
        this.width = width;
        this.height = height;
    }

    public static Optional<PngInfo> parse(byte[] head) {
        if (head == null || head.length < 24 || !Arrays.equals(Arrays.copyOf(head, 8), SIGNATURE)
                || head[12] != 'I' || head[13] != 'H' || head[14] != 'D' || head[15] != 'R') {
            return Optional.empty();
        }
        long w = readInt(head, 16);
        long h = readInt(head, 20);
        if (w <= 0 || h <= 0 || w > 8192 || h > 8192) {
            return Optional.empty();
        }
        return Optional.of(new PngInfo((int) w, (int) h));
    }

    public static Optional<PngInfo> read(Path file) {
        try (InputStream in = Files.newInputStream(file)) {
            return parse(in.readNBytes(24));
        } catch (IOException e) {
            return Optional.empty();
        }
    }

    /** Skin textures: exactly 64×64 (the launcher converts legacy 64×32). */
    public static boolean validSkin(int width, int height) {
        return width == 64 && height == 64;
    }

    /** Capes: 2:1, width 64..512, as the launcher validates them. */
    public static boolean validCape(int width, int height) {
        return width >= 64 && width <= 512 && width == height * 2;
    }

    private static long readInt(byte[] b, int off) {
        return ((b[off] & 0xFFL) << 24) | ((b[off + 1] & 0xFFL) << 16) | ((b[off + 2] & 0xFFL) << 8) | (b[off + 3] & 0xFFL);
    }
}
