package dev.phasecore.os;

import com.mojang.blaze3d.platform.NativeImage;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.platform.win32.BaseTSD;
import com.sun.jna.win32.StdCallLibrary;
import dev.phasecore.compat.GameCompat;
import dev.phasecore.lan.LanStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.IntBinaryOperator;

/** Puts a picture into the Windows clipboard. Other systems have no such call in the game's libraries. */
public final class ClipboardImage {
    private static final Logger LOGGER = LoggerFactory.getLogger("phase-core");
    private static final int CF_DIB = 8;
    private static final int GMEM_MOVEABLE = 2;
    private static final int HEADER = 40;
    /** Another program may hold the clipboard for a moment. */
    private static final int TRIES = 5;

    private interface User32 extends StdCallLibrary {
        boolean OpenClipboard(Pointer window);

        boolean EmptyClipboard();

        Pointer SetClipboardData(int format, Pointer memory);

        boolean CloseClipboard();
    }

    private interface Kernel32 extends StdCallLibrary {
        Pointer GlobalAlloc(int flags, BaseTSD.SIZE_T bytes);

        Pointer GlobalLock(Pointer memory);

        boolean GlobalUnlock(Pointer memory);

        Pointer GlobalFree(Pointer memory);
    }

    /** Loaded on first use, and only on Windows. */
    private static final class Api {
        private static final User32 USER = Native.load("user32", User32.class);
        private static final Kernel32 KERNEL = Native.load("kernel32", Kernel32.class);
    }

    private ClipboardImage() {
    }

    public static boolean supported() {
        return LanStatus.windows();
    }

    /**
     * Reads a PNG and copies it; call off the render thread.
     *
     * @param window native handle of the game window, the owner of the data
     */
    public static boolean copy(Path png, long window) {
        if (!supported()) {
            return false;
        }
        try (InputStream in = Files.newInputStream(png); NativeImage image = NativeImage.read(in)) {
            return put(dib(image.getWidth(), image.getHeight(), (x, y) -> GameCompat.pixelAbgr(image, x, y)), window);
        } catch (IOException | RuntimeException | LinkageError e) {
            LOGGER.warn("Phase Core: the screenshot was not copied: {}", e.toString());
            return false;
        }
    }

    /** A bottom-up 24-bit bitmap with its header, from pixels as 0xAABBGGRR. */
    static byte[] dib(int width, int height, IntBinaryOperator abgr) {
        int stride = (width * 3 + 3) / 4 * 4;
        ByteBuffer out = ByteBuffer.allocate(HEADER + stride * height).order(ByteOrder.LITTLE_ENDIAN);
        out.putInt(HEADER).putInt(width).putInt(height).putShort((short) 1).putShort((short) 24)
                .putInt(0).putInt(stride * height).putInt(0).putInt(0).putInt(0).putInt(0);
        byte[] bytes = out.array();
        for (int y = 0; y < height; y++) {
            int at = HEADER + (height - 1 - y) * stride;
            for (int x = 0; x < width; x++) {
                int c = abgr.applyAsInt(x, y);
                bytes[at++] = (byte) (c >> 16);
                bytes[at++] = (byte) (c >> 8);
                bytes[at++] = (byte) c;
            }
        }
        return bytes;
    }

    private static boolean put(byte[] dib, long window) {
        Pointer memory = Api.KERNEL.GlobalAlloc(GMEM_MOVEABLE, new BaseTSD.SIZE_T(dib.length));
        if (memory == null) {
            return false;
        }
        Pointer data = Api.KERNEL.GlobalLock(memory);
        boolean given = false;
        if (data != null) {
            data.write(0, dib, 0, dib.length);
            Api.KERNEL.GlobalUnlock(memory);
            if (open(window == 0 ? null : new Pointer(window))) {
                // once the clipboard has the memory, Windows owns and frees it
                given = Api.USER.EmptyClipboard() && Api.USER.SetClipboardData(CF_DIB, memory) != null;
                Api.USER.CloseClipboard();
            }
        }
        if (!given) {
            Api.KERNEL.GlobalFree(memory);
        }
        return given;
    }

    private static boolean open(Pointer window) {
        for (int i = 0; i < TRIES; i++) {
            if (Api.USER.OpenClipboard(window)) {
                return true;
            }
            try {
                Thread.sleep(20);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return false;
    }
}
