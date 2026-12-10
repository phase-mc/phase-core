package dev.phasecore.skin;

import dev.phasecore.PhaseCoreClient;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.util.Identifier;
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
    public static Optional<Identifier> load(Path file, SkinPathPolicy.Kind kind, String prefix) {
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
            Identifier id = Identifier.of(PhaseCoreClient.MOD_ID, prefix + "_" + COUNTER.incrementAndGet());
            MinecraftClient.getInstance().getTextureManager().registerTexture(id, new NativeImageBackedTexture(image));
            return Optional.of(id);
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("Phase Core: texture {} was not loaded: {}", file.getFileName(), e.getMessage());
            return Optional.empty();
        }
    }

    public static boolean validSize(int w, int h, SkinPathPolicy.Kind kind) {
        return kind == SkinPathPolicy.Kind.SKIN ? PngInfo.validSkin(w, h) : PngInfo.validCape(w, h);
    }

    public static void release(Identifier id) {
        if (id != null) {
            MinecraftClient.getInstance().getTextureManager().destroyTexture(id);
        }
    }
}
