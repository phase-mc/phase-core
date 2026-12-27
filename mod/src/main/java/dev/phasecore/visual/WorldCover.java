package dev.phasecore.visual;

import com.mojang.blaze3d.platform.NativeImage;
import dev.phasecore.combat.ShadowPass;
import dev.phasecore.compat.GameCompat;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.world.level.storage.LevelResource;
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
    public static void tick(Minecraft client) {
        if (!client.isLocalServer() || ShadowPass.active()) {
            return;
        }
        IntegratedServer server = client.getSingleplayerServer();
        if (server == null || server.isStopped() || done.get() == server) {
            return;
        }
        long now = Util.getMillis();
        if (now - lastTry < RETRY_MS) {
            return;
        }
        lastTry = now;
        if (client.levelRenderer.countRenderedSections() <= 10 || !client.levelRenderer.hasRenderedAllSections()) {
            return;
        }
        try {
            Path target = server.getWorldPath(LevelResource.ROOT).normalize().resolve(FILE);
            GameCompat.screenshot(client.getMainRenderTarget(), frame -> Util.ioPool().execute(() -> write(frame, target)));
        } catch (RuntimeException e) {
            LOGGER.warn("Phase Core: could not capture the world cover", e);
            return;
        }
        done = new WeakReference<>(server);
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
            cover.writeToFile(target);
        } catch (Exception e) {
            LOGGER.warn("Phase Core: could not save the world cover", e);
        }
    }
}
