package dev.phasecore.skin;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Decides which texture files the mod may read. Paths in skin.json are not trusted: a file is used only
 * when it is a regular .png inside an allowed folder after resolving "..", links and junctions.
 *
 * <p>Allowed folders: the launcher's {@code <appData>/skins} and {@code <appData>/capes} (appData is
 * derived from the game folder layout in docs/contract.md), and the mod's own
 * {@code <gameDir>/config/phase-core/skins|capes}.
 */
public final class SkinPathPolicy {
    public enum Kind { SKIN, CAPE }

    public static final long MAX_FILE_BYTES = 2L * 1024 * 1024;

    private final Path launcherData;
    private final List<Path> skinRoots = new ArrayList<>();
    private final List<Path> capeRoots = new ArrayList<>();

    public SkinPathPolicy(Path gameDir) {
        Path game = gameDir.toAbsolutePath().normalize();
        this.launcherData = launcherDataDir(game).orElse(null);
        Path own = game.resolve("config").resolve("phase-core");
        if (launcherData != null) {
            skinRoots.add(launcherData.resolve("skins"));
            capeRoots.add(launcherData.resolve("capes"));
        }
        skinRoots.add(own.resolve("skins"));
        capeRoots.add(own.resolve("capes"));
    }

    /**
     * The launcher keeps profiles in {@code <appData>/game} (default profile) and
     * {@code <appData>/profiles/<id>}; any other layout means the game was not started by the launcher.
     */
    public static Optional<Path> launcherDataDir(Path gameDir) {
        Path game = gameDir.toAbsolutePath().normalize();
        Path parent = game.getParent();
        if (parent == null || game.getFileName() == null) {
            return Optional.empty();
        }
        String name = game.getFileName().toString();
        if (name.equals("game")) {
            return Optional.of(parent);
        }
        if (parent.getFileName() != null && parent.getFileName().toString().equals("profiles")
                && name.matches("[a-z0-9-]{1,40}") && parent.getParent() != null) {
            return Optional.of(parent.getParent());
        }
        return Optional.empty();
    }

    public Optional<Path> launcherData() {
        return Optional.ofNullable(launcherData);
    }

    public Path ownCapesDir(Path gameDir) {
        return gameDir.toAbsolutePath().normalize().resolve("config").resolve("phase-core").resolve("capes");
    }

    public List<Path> roots(Kind kind) {
        return List.copyOf(kind == Kind.SKIN ? skinRoots : capeRoots);
    }

    /** The real path of an allowed texture file, or empty. */
    public Optional<Path> resolve(String raw, Kind kind) {
        if (raw == null || raw.isBlank() || raw.length() > 1024 || raw.indexOf('\0') >= 0) {
            return Optional.empty();
        }
        Path path;
        try {
            path = Path.of(raw);
        } catch (InvalidPathException e) {
            return Optional.empty();
        }
        if (!path.isAbsolute()) {
            return Optional.empty();
        }
        String fileName = path.getFileName() == null ? "" : path.getFileName().toString().toLowerCase(Locale.ROOT);
        if (!fileName.endsWith(".png")) {
            return Optional.empty();
        }
        try {
            Path normalized = path.normalize();
            if (!Files.isRegularFile(normalized, LinkOption.NOFOLLOW_LINKS) && !Files.isRegularFile(normalized)) {
                return Optional.empty();
            }
            Path real = normalized.toRealPath();
            if (!Files.isRegularFile(real) || Files.size(real) > MAX_FILE_BYTES) {
                return Optional.empty();
            }
            for (Path root : kind == Kind.SKIN ? skinRoots : capeRoots) {
                if (!Files.isDirectory(root)) {
                    continue;
                }
                Path realRoot = root.toRealPath();
                if (real.startsWith(realRoot) && !real.equals(realRoot)) {
                    return Optional.of(real);
                }
            }
        } catch (IOException | SecurityException e) {
            return Optional.empty();
        }
        return Optional.empty();
    }
}
