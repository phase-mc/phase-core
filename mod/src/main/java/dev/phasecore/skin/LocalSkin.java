package dev.phasecore.skin;

import dev.phasecore.PhaseCoreClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.resources.DefaultPlayerSkin;
//? if >=1.21
import net.minecraft.client.resources.PlayerSkin;
//? if >=1.21.9
/*import net.minecraft.core.ClientAsset;*/
import net.minecraft.resources.ResourceLocation;
//? if >=1.21.9
/*import net.minecraft.world.entity.player.PlayerModelType;*/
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
    private ResourceLocation skin;
    private ResourceLocation cape;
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
        ResourceLocation oldSkin = skin;
        ResourceLocation oldCape = cape;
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

    public ResourceLocation capeTexture() {
        return cape;
    }

    /** Skin texture and model for previews; falls back to the default skin of the session UUID. */
    public ResourceLocation skinTexture() {
        //? if >=1.21.9 {
        /*return skin != null ? skin : fallback().body().texturePath();
        *///?} else if >=1.21 {
        return skin != null ? skin : fallback().texture();
        //?} else {
        /*return skin != null ? skin : DefaultPlayerSkin.getDefaultSkin(uuid());
        *///?}
    }

    public boolean slim() {
        //? if >=1.21.9 {
        /*return skin != null ? slim : fallback().model() == PlayerModelType.SLIM;
        *///?} else if >=1.21 {
        return skin != null ? slim : fallback().model() == PlayerSkin.Model.SLIM;
        //?} else {
        /*return skin != null ? slim : "slim".equals(DefaultPlayerSkin.getSkinModelName(uuid()));
        *///?}
    }

    private static boolean local(AbstractClientPlayer player) {
        Minecraft client = Minecraft.getInstance();
        if (player == client.player) {
            return true;
        }
        UUID session = client.getUser().getProfileId();
        return session != null && session.equals(player.getUUID());
    }

    //? if >=1.21 {
    private PlayerSkin fallback() {
        UUID uuid = Minecraft.getInstance().getUser().getProfileId();
        return DefaultPlayerSkin.get(uuid == null ? new UUID(0L, 0L) : uuid);
    }

    /** Replacement textures for the local player, or null to keep vanilla. */
    public PlayerSkin override(AbstractClientPlayer player, PlayerSkin original) {
        if (skin == null && cape == null || original == null) {
            return null;
        }
        if (!local(player)) {
            return null;
        }
        //? if >=1.21.9 {
        /*return new PlayerSkin(
                skin != null ? new ClientAsset.ResourceTexture(skin, skin) : original.body(),
                cape != null ? new ClientAsset.ResourceTexture(cape, cape) : original.cape(),
                cape != null ? null : original.elytra(),
                skin != null ? (slim ? PlayerModelType.SLIM : PlayerModelType.WIDE) : original.model(),
                original.secure());
        *///?} else {
        return new PlayerSkin(
                skin != null ? skin : original.texture(),
                original.textureUrl(),
                cape != null ? cape : original.capeTexture(),
                cape != null ? null : original.elytraTexture(),
                skin != null ? (slim ? PlayerSkin.Model.SLIM : PlayerSkin.Model.WIDE) : original.model(),
                original.secure());
        //?}
    }
    //?} else {
    /*private static UUID uuid() {
        UUID uuid = Minecraft.getInstance().getUser().getProfileId();
        return uuid == null ? new UUID(0L, 0L) : uuid;
    }

    /^* Replacement textures for the local player; everything not replaced stays as it is. ^/
    public ResourceLocation skin(AbstractClientPlayer player, ResourceLocation original) {
        return skin != null && local(player) ? skin : original;
    }

    public ResourceLocation cape(AbstractClientPlayer player, ResourceLocation original) {
        return cape != null && local(player) ? cape : original;
    }

    /^* Without a texture of their own the wings take the one of the cape. ^/
    public ResourceLocation elytra(AbstractClientPlayer player, ResourceLocation original) {
        return cape != null && local(player) ? null : original;
    }

    public String model(AbstractClientPlayer player, String original) {
        return skin != null && local(player) ? (slim ? "slim" : "default") : original;
    }
    *///?}

    public static String modId() {
        return PhaseCoreClient.MOD_ID;
    }
}
