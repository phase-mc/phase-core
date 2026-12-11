package dev.phasecore.visual;

import dev.phasecore.combat.ShadowPass;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.util.ScreenshotRecorder;
import net.minecraft.server.integrated.IntegratedServer;
import net.minecraft.util.Util;
import net.minecraft.util.WorldSavePath;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.lang.ref.WeakReference;

/**
 * The sharp cover of a world: once per singleplayer session, right after the world is drawn (before the HUD), the frame
 * is cut to 16:9 around the centre, scaled to 640x360 and written as {@code phase-cover.png} into the world folder.
 * It is taken under the same conditions as the game's own 64x64 icon, which stays untouched.
 */
public final class WorldCover {
    public static final String FILE = "phase-cover.png";
    private static final int WIDTH = 640;
    private static final int HEIGHT = 360;
    private static final long RETRY_MS = 1000L;
    private static final Logger LOGGER = LoggerFactory.getLogger("phase-core");

    private static WeakReference<IntegratedServer> done = new WeakReference<>(null);
    private static long lastTry;

    private WorldCover() {
    }

    /** Called after the world is rendered, on the render thread. */
    public static void tick(MinecraftClient client) {
        if (!client.isInSingleplayer() || ShadowPass.active()) {
            return;
        }
        IntegratedServer server = client.getServer();
        if (server == null || server.isStopped() || done.get() == server) {
            return;
        }
        long now = Util.getMeasuringTimeMs();
        if (now - lastTry < RETRY_MS) {
            return;
        }
        lastTry = now;
        if (client.worldRenderer.getCompletedChunkCount() <= 10 || !client.worldRenderer.isTerrainRenderComplete()) {
            return;
        }
        Path target;
        NativeImage frame;
        try {
            target = server.getSavePath(WorldSavePath.ROOT).normalize().resolve(FILE);
            frame = ScreenshotRecorder.takeScreenshot(client.getFramebuffer());
        } catch (RuntimeException e) {
            LOGGER.warn("Phase Core: could not capture the world cover", e);
            return;
        }
        done = new WeakReference<>(server);
        Util.getIoWorkerExecutor().execute(() -> write(frame, target));
    }

    private static void write(NativeImage frame, Path target) {
        try (frame; NativeImage cover = new NativeImage(WIDTH, HEIGHT, false)) {
            int w = frame.getWidth();
            int h = frame.getHeight();
            int cw = w;
            int ch = h;
            if ((long) w * HEIGHT > (long) h * WIDTH) {
                cw = (int) ((long) h * WIDTH / HEIGHT);
            } else {
                ch = (int) ((long) w * HEIGHT / WIDTH);
            }
            if (cw < 1 || ch < 1) {
                return;
            }
            frame.resizeSubRectTo((w - cw) / 2, (h - ch) / 2, cw, ch, cover);
            cover.writeTo(target);
        } catch (Exception e) {
            LOGGER.warn("Phase Core: could not save the world cover", e);
        }
    }
}
