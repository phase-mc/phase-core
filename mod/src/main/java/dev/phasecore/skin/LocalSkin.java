package dev.phasecore.skin;

import dev.phasecore.PhaseCoreClient;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.util.DefaultSkinHelper;
import net.minecraft.client.util.SkinTextures;
import net.minecraft.util.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Optional;
import java.util.UUID;

/**
 * Skin and cape of the local player from skin.json. Textures are loaded on the render thread,
 * the file is re-read when it changes on disk (the launcher may write it while the game runs).
 */
public final class LocalSkin {
    private static final Logger LOGGER = LoggerFactory.getLogger("phase-core");
    private static final LocalSkin INSTANCE = new LocalSkin();
    private static final int POLL_TICKS = 40;

    private Path gameDir;
    private Path file;
    private SkinPathPolicy policy;
    private SkinSettings settings = new SkinSettings();
    private long modified = Long.MIN_VALUE;
    private int pollTicks;
    private Identifier skin;
    private Identifier cape;
    private boolean slim;
    private boolean loaded;
    private int version;

    private LocalSkin() {
    }

    public static LocalSkin get() {
        return INSTANCE;
    }

    public void init(Path gameDir, Path configDir) {
        this.gameDir = gameDir;
        this.file = configDir.resolve("skin.json");
        this.policy = new SkinPathPolicy(gameDir);
    }

    public SkinPathPolicy policy() {
        return policy;
    }

    public SkinSettings settings() {
        return settings.copy();
    }

    /** Bumped whenever textures change, so previews can refresh. */
    public int version() {
        return version;
    }

    public void tick() {
        if (file == null) {
            return;
        }
        if (!loaded) {
            reload();
            return;
        }
        if (++pollTicks < POLL_TICKS) {
            return;
        }
        pollTicks = 0;
        long now = lastModified();
        if (now != modified) {
            reload();
        }
    }

    private long lastModified() {
        try {
            return Files.isRegularFile(file) ? Files.getLastModifiedTime(file).toMillis() : -1L;
        } catch (IOException e) {
            return -1L;
        }
    }

    /** Re-reads skin.json and swaps textures. */
    public void reload() {
        loaded = true;
        modified = lastModified();
        settings = SkinSettingsIO.read(file).orElseGet(SkinSettings::new);
        Identifier oldSkin = skin;
        Identifier oldCape = cape;
        skin = settings.hasSkin()
                ? policy.resolve(settings.cachedTexturePath, SkinPathPolicy.Kind.SKIN)
                .flatMap(p -> TextureLoader.load(p, SkinPathPolicy.Kind.SKIN, "skin")).orElse(null)
                : null;
        cape = settings.hasCape()
                ? policy.resolve(settings.capePath, SkinPathPolicy.Kind.CAPE)
                .flatMap(p -> TextureLoader.load(p, SkinPathPolicy.Kind.CAPE, "cape")).orElse(null)
                : null;
        slim = settings.slim;
        TextureLoader.release(oldSkin);
        TextureLoader.release(oldCape);
        version++;
    }

    /** Saves a new selection to skin.json and applies it at once. */
    public boolean apply(SkinSettings next) {
        try {
            SkinSettingsIO.write(file, next);
        } catch (IOException e) {
            LOGGER.error("Phase Core: could not save skin.json", e);
            return false;
        }
        reload();
        return true;
    }

    /** The mascot chosen in skin.json, one of {@link SkinSettings#MASCOTS}. */
    public String mascot() {
        return settings.mascot;
    }

    /**
     * Writes a new mascot into skin.json, keeping every other field, and uses it at once. False for a mascot outside
     * the contract or when the file cannot be written.
     */
    public boolean setMascot(String id) {
        if (file == null || !SkinSettings.knownMascot(id)) {
            return false;
        }
        if (id.equals(settings.mascot)) {
            return true;
        }
        try {
            if (!SkinSettingsIO.writeMascot(file, id)) {
                return false;
            }
        } catch (IOException e) {
            LOGGER.error("Phase Core: could not save the mascot to skin.json", e);
            return false;
        }
        // the textures are the same, so only the mascot changes; the poll must not read the file again for it
        settings.mascot = id;
        modified = lastModified();
        return true;
    }

    /** Path of a built-in Phase cape on disk, copied from the mod resources when the launcher has not. */
    public Optional<Path> builtinCapePath(String id) {
        if (!LauncherLibrary.isBuiltinCape(id)) {
            return Optional.empty();
        }
        Optional<Path> data = policy.launcherData();
        if (data.isPresent()) {
            Path launcherCopy = data.get().resolve("capes").resolve(id + ".png");
            if (policy.resolve(launcherCopy.toString(), SkinPathPolicy.Kind.CAPE).isPresent()) {
                return Optional.of(launcherCopy);
            }
        }
        Path own = policy.ownCapesDir(gameDir).resolve(id + ".png");
        if (!Files.isRegularFile(own)) {
            try (InputStream in = LocalSkin.class.getResourceAsStream("/assets/phase-core/textures/cape/" + id + ".png")) {
                if (in == null) {
                    return Optional.empty();
                }
                Files.createDirectories(own.getParent());
                Path tmp = own.resolveSibling(id + ".png.tmp");
                Files.copy(in, tmp, StandardCopyOption.REPLACE_EXISTING);
                Files.move(tmp, own, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException e) {
                LOGGER.warn("Phase Core: could not extract cape {}", id, e);
                return Optional.empty();
            }
        }
        return Optional.of(own);
    }

    public boolean hasCustomSkin() {
        return skin != null;
    }

    public Identifier capeTexture() {
        return cape;
    }

    /** Skin texture and model for previews; falls back to the default skin of the session UUID. */
    public Identifier skinTexture() {
        return skin != null ? skin : fallback().texture();
    }

    public boolean slim() {
        return skin != null ? slim : fallback().model() == SkinTextures.Model.SLIM;
    }

    private SkinTextures fallback() {
        UUID uuid = MinecraftClient.getInstance().getSession().getUuidOrNull();
        return DefaultSkinHelper.getSkinTextures(uuid == null ? new UUID(0L, 0L) : uuid);
    }

    /** Replacement textures for the local player, or null to keep vanilla. */
    public SkinTextures override(AbstractClientPlayerEntity player, SkinTextures original) {
        if (skin == null && cape == null || original == null) {
            return null;
        }
        MinecraftClient client = MinecraftClient.getInstance();
        boolean local = player == client.player;
        if (!local) {
            UUID session = client.getSession().getUuidOrNull();
            local = session != null && session.equals(player.getUuid());
        }
        if (!local) {
            return null;
        }
        return new SkinTextures(
                skin != null ? skin : original.texture(),
                original.textureUrl(),
                cape != null ? cape : original.capeTexture(),
                cape != null ? null : original.elytraTexture(),
                skin != null ? (slim ? SkinTextures.Model.SLIM : SkinTextures.Model.WIDE) : original.model(),
                original.secure());
    }

    public static String modId() {
        return PhaseCoreClient.MOD_ID;
    }
}
