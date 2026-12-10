package dev.phasecore.ui.render;

import org.lwjgl.system.MemoryUtil;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * How the Phase faces (Onest, Unbounded, JetBrains Mono) are rasterized by the game's FreeType font loader
 * (mixins in {@code dev.phasecore.mixin}). Only faces loaded from {@code phase-core:} font files are touched;
 * vanilla and other fonts keep the stock path.
 *
 * <p>Three things made small Phase text look torn and pixelated, and each is fixed here:
 * <ol>
 *   <li>Hinting. The shipped static instances carry no hinting instructions, so FreeType ran its full auto-hinter
 *   in normal mode, which snaps vertical stems to whole pixels in both directions and bends round letters
 *   at 11–14 px. Phase faces use light auto-hinting instead: only heights are aligned to the pixel grid
 *   (baseline, x-height, cap height stay sharp), letter shapes and widths are kept.</li>
 *   <li>Coverage cut-off. The vanilla text shader discards every fragment under 10 % alpha, which erased
 *   the soft edge pixels of thin strokes and left a jagged staircase. Coverage that carries real ink is
 *   lifted above that threshold.</li>
 *   <li>Linear blending. Light text on the dark Phase panels blended in sRGB reads thinner than it is
 *   drawn; a mild gamma lift on coverage gives stems their weight back without bloating them.</li>
 * </ol>
 * Pen advances of Phase faces are whole pixels, so with the pixel-snapped origin in {@link Txt} every
 * glyph bitmap lands texel-to-pixel.
 */
public final class FontRaster {
    /** {@code FT_LOAD_TARGET_LIGHT}: auto-hint along the vertical axis only. */
    public static final int LOAD_TARGET_LIGHT = 1 << 16;
    /** {@code FT_LOAD_FORCE_AUTOHINT}. */
    public static final int LOAD_FORCE_AUTOHINT = 1 << 5;
    /** Bits of the load target (render mode) inside the load flags. */
    private static final int TARGET_MASK = 0xF << 16;
    /** Vanilla text shaders discard fragments with alpha below 0.1. */
    public static final int SHADER_CUTOFF = 26;
    /** Raw coverage below this is anti-aliasing noise and stays empty. */
    public static final int NOISE = 6;
    /** Gamma lift for light text on dark panels (coverage^(1/GAMMA)). */
    public static final double GAMMA = 1.35;

    private static final Set<Long> FACES = ConcurrentHashMap.newKeySet();
    private static final byte[] LUT = buildLut();

    private FontRaster() {
    }

    public static void register(long face) {
        if (face != 0L) {
            FACES.add(face);
        }
    }

    public static void unregister(long face) {
        FACES.remove(face);
    }

    public static boolean isPhase(long face) {
        return face != 0L && FACES.contains(face);
    }

    /** Load flags for a Phase face: the same call, light auto-hinting as the target. */
    public static int loadFlags(int vanillaFlags) {
        return (vanillaFlags & ~TARGET_MASK) | LOAD_TARGET_LIGHT | LOAD_FORCE_AUTOHINT;
    }

    /** Whole-pixel pen advance. */
    public static float advance(float advance) {
        return Math.round(advance);
    }

    /** Shaped coverage for a raw 8-bit FreeType coverage value. */
    public static int coverage(int raw) {
        return LUT[raw & 0xFF] & 0xFF;
    }

    static byte[] buildLut() {
        byte[] lut = new byte[256];
        for (int i = 0; i < 256; i++) {
            int v;
            if (i < NOISE) {
                v = 0;
            } else {
                v = (int) Math.round(255.0 * Math.pow(i / 255.0, 1.0 / GAMMA));
                v = Math.max(SHADER_CUTOFF, Math.min(255, v));
            }
            lut[i] = (byte) v;
        }
        return lut;
    }

    /** Applies {@link #coverage} to a freshly rendered 8-bit glyph bitmap in native memory. */
    public static void shapeCoverage(long pointer, int count) {
        if (pointer == 0L || count <= 0) {
            return;
        }
        for (int i = 0; i < count; i++) {
            long at = pointer + i;
            byte b = MemoryUtil.memGetByte(at);
            MemoryUtil.memPutByte(at, LUT[b & 0xFF]);
        }
    }
}
