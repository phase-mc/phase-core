package dev.phasecore.sync;

import net.minecraft.client.MinecraftClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;

/**
 * Keeps the game language and the accent in step with launcher-sync.json: the launcher's values win at start, a change
 * made in game (Phase settings, the vanilla language screen, the accent in the Pult) is written back.
 */
public final class LanguageSync {
    private static final Logger LOGGER = LoggerFactory.getLogger("phase-core");
    private static Path file;
    private static String lastGameLanguage;

    private LanguageSync() {
    }

    public static void init(Path configDir) {
        file = configDir.resolve("launcher-sync.json");
    }

    public static Optional<LauncherSync> read() {
        return file == null ? Optional.empty() : LauncherSyncIO.read(file);
    }

    /** The accent the launcher wrote, or null when it wrote none (an older launcher) or there is no file. */
    public static String launcherAccent() {
        return read().map(s -> s.accent).orElse(null);
    }

    /** Tells the launcher the accent chosen in game; only "accent" is rewritten. */
    public static void writeAccent(String accent) {
        if (file == null) {
            return;
        }
        try {
            LauncherSyncIO.writeAccent(file, accent);
        } catch (IOException | IllegalArgumentException e) {
            LOGGER.warn("Phase Core: could not update launcher-sync.json: {}", e.getMessage());
        }
    }

    /** At client start: switch to the launcher language if the game still has another one. */
    public static void applyOnStart(MinecraftClient client) {
        Optional<LauncherSync> sync = read();
        String current = client.options.language;
        if (sync.isPresent() && sync.get().language != null && !LauncherSync.matches(sync.get().language, current)) {
            String code = LauncherSync.gameLanguage(sync.get().language);
            switchTo(client, code);
            lastGameLanguage = code;
            return;
        }
        lastGameLanguage = current;
    }

    /** "ru" or "en", as chosen in the Phase settings. */
    public static void choose(MinecraftClient client, String syncLanguage) {
        String code = LauncherSync.gameLanguage(syncLanguage);
        if (!code.equals(client.options.language)) {
            switchTo(client, code);
        }
    }

    /**
     * Any game language from the Phase settings list. Russian and English reach launcher-sync.json
     * through {@link #tick}, like a change in the vanilla language screen.
     */
    public static void chooseGame(MinecraftClient client, String gameCode) {
        if (gameCode != null && !gameCode.equals(client.options.language)) {
            switchTo(client, gameCode);
        }
    }

    public static String currentSyncLanguage(MinecraftClient client) {
        String s = LauncherSync.syncLanguage(client.options.language);
        return s == null ? LauncherSync.EN : s;
    }

    private static void switchTo(MinecraftClient client, String code) {
        client.options.language = code;
        client.getLanguageManager().setLanguage(code);
        client.options.write();
        client.reloadResources();
    }

    /** Writes the language back when it changed in game. Cheap string compare per tick. */
    public static void tick(MinecraftClient client) {
        if (file == null || client.options == null || lastGameLanguage == null) {
            return;
        }
        String now = client.options.language;
        if (now.equals(lastGameLanguage)) {
            return;
        }
        lastGameLanguage = now;
        String sync = LauncherSync.syncLanguage(now);
        if (sync == null) {
            return;
        }
        try {
            LauncherSyncIO.writeLanguage(file, sync);
        } catch (IOException e) {
            LOGGER.warn("Phase Core: could not update launcher-sync.json: {}", e.getMessage());
        }
    }
}
