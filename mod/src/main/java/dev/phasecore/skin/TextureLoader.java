package dev.phasecore.skin;

import com.mojang.blaze3d.platform.NativeImage;
import dev.phasecore.PhaseCoreClient;
import dev.phasecore.compat.GameCompat;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

/** Loads checked PNG files into GPU textures under unique ids. Render thread only. */
public final class TextureLoader {
    private static final Logger LOGGER = LoggerFactory.getLogger("phase-core");
    private static final AtomicInteger COUNTER = new AtomicInteger();

    private TextureLoader() {
    }

    /** Loads a texture that already passed {@link SkinPathPolicy}; checks the image size again. */
    public static Optional<ResourceLocation> load(Path file, SkinPathPolicy.Kind kind, String prefix) {
        Optional<PngInfo> info = PngInfo.read(file);
        if (info.isEmpty() || !validSize(info.get().width, info.get().height, kind)) {
            return Optional.empty();
        }
        try (InputStream in = Files.newInputStream(file)) {
            NativeImage image = NativeImage.read(in);
            if (!validSize(image.getWidth(), image.getHeight(), kind)) {
                image.close();
                return Optional.empty();
            }
            ResourceLocation id = ResourceLocation.fromNamespaceAndPath(PhaseCoreClient.MOD_ID, prefix + "_" + COUNTER.incrementAndGet());
            Minecraft.getInstance().getTextureManager().register(id, GameCompat.texture("Phase Core " + prefix, image, false));
            return Optional.of(id);
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("Phase Core: texture {} was not loaded: {}", file.getFileName(), e.getMessage());
            return Optional.empty();
        }
    }

    public static boolean validSize(int w, int h, SkinPathPolicy.Kind kind) {
        return kind == SkinPathPolicy.Kind.SKIN ? PngInfo.validSkin(w, h) : PngInfo.validCape(w, h);
    }

    public static void release(ResourceLocation id) {
        if (id != null) {
            Minecraft.getInstance().getTextureManager().release(id);
        }
    }
}
