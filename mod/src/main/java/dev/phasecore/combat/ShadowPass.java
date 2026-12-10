package dev.phasecore.combat;

import java.lang.reflect.Method;

/**
 * Whether a shader mod is drawing its shadow map right now, so marks and particles stay out of shadows, and whether a
 * shader pack is on at all. Asked through the public API of the shader mod by reflection; without that mod the answer
 * is always no and nothing is loaded.
 */
public final class ShadowPass {
    private static final String API = "net.irisshaders.iris.api.v0.IrisApi";
    private static final Object[] NO_ARGS = new Object[0];
    private static boolean looked;
    private static Object instance;
    private static Method shadow;
    private static Method pack;
    private static final long PACK_RECHECK_NANOS = 500_000_000L;
    private static long packCheckedAt;
    private static boolean packInUse;

    private ShadowPass() {
    }

    private static void look() {
        if (looked) {
            return;
        }
        looked = true;
        try {
            Class<?> api = Class.forName(API, false, ShadowPass.class.getClassLoader());
            instance = api.getMethod("getInstance").invoke(null);
            shadow = api.getMethod("isRenderingShadowPass");
            pack = api.getMethod("isShaderPackInUse");
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            instance = null;
            shadow = null;
            pack = null;
        }
    }

    public static boolean active() {
        look();
        if (shadow == null) {
            return false;
        }
        try {
            return (Boolean) shadow.invoke(instance, NO_ARGS);
        } catch (ReflectiveOperationException | RuntimeException e) {
            shadow = null;
            return false;
        }
    }

    /**
     * True while a shader pack draws the world (then see-through hands fall back to a tint only). The answer changes
     * only when the player switches packs, so it is asked at most twice a second instead of every frame.
     */
    public static boolean shaderPackInUse() {
        long now = System.nanoTime();
        if (now - packCheckedAt < PACK_RECHECK_NANOS && packCheckedAt != 0L) {
            return packInUse;
        }
        packCheckedAt = now;
        look();
        if (pack == null) {
            return packInUse = false;
        }
        try {
            return packInUse = (Boolean) pack.invoke(instance, NO_ARGS);
        } catch (ReflectiveOperationException | RuntimeException e) {
            pack = null;
            return packInUse = false;
        }
    }
}
