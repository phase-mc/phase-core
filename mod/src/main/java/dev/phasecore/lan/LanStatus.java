package dev.phasecore.lan;

import com.sun.jna.Native;
import com.sun.jna.platform.win32.Advapi32Util;
import com.sun.jna.platform.win32.Kernel32;
import com.sun.jna.platform.win32.Tlhelp32;
import com.sun.jna.platform.win32.WinBase;
import com.sun.jna.platform.win32.WinDef;
import com.sun.jna.platform.win32.WinNT;
import com.sun.jna.platform.win32.WinReg;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.server.IntegratedServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/**
 * What the game knows about playing with friends: Phase Companion and voice chat (loaded mods),
 * the Phase LAN desktop app (Windows: registry + LocalAppData paths and running process) and whether
 * this world is open to the network. The process check runs off-thread, at most every 10 seconds.
 */
public final class LanStatus {
    private static final Logger LOGGER = LoggerFactory.getLogger("phase-core");
    private static final String[] COMPANION_IDS = {"phase-companion", "phase_companion", "phasecompanion"};
    private static final String UNINSTALL_KEY = "Software\\Microsoft\\Windows\\CurrentVersion\\Uninstall\\Phase";
    private static final String LAN_EXE = "Phase.exe";
    private static final long REFRESH_MS = 10_000L;

    public enum Desktop { RUNNING, STOPPED, NOT_INSTALLED, UNSUPPORTED, UNKNOWN }

    private static volatile Desktop desktop = Desktop.UNKNOWN;
    private static volatile long checkedAt;
    private static volatile boolean checking;

    private LanStatus() {
    }

    public static Optional<String> companionVersion() {
        for (String id : COMPANION_IDS) {
            Optional<ModContainer> mod = FabricLoader.getInstance().getModContainer(id);
            if (mod.isPresent()) {
                return Optional.of(mod.get().getMetadata().getVersion().getFriendlyString());
            }
        }
        return Optional.empty();
    }

    public static Optional<String> voiceChatVersion() {
        return FabricLoader.getInstance().getModContainer("voicechat")
                .map(m -> m.getMetadata().getVersion().getFriendlyString());
    }

    /** Port when the integrated server is published to LAN, else -1. */
    public static int openPort(Minecraft client) {
        IntegratedServer server = client.getSingleplayerServer();
        return server != null && server.isPublished() ? server.getPort() : -1;
    }

    public static boolean windows() {
        return Util.getPlatform() == Util.OS.WINDOWS;
    }

    /**
     * Resolves {@code Phase.exe} from registry {@code InstallLocation} (possibly quoted), then
     * {@code %LOCALAPPDATA%\Phase\Phase.exe}, then {@code %LOCALAPPDATA%\Programs\Phase\Phase.exe}.
     */
    public static Optional<Path> resolveExe(String installLocation, Path localAppData) {
        if (installLocation != null) {
            String trimmed = stripQuotes(installLocation);
            if (!trimmed.isEmpty()) {
                Optional<Path> fromReg = checkExe(trimmed);
                if (fromReg.isPresent()) {
                    return fromReg;
                }
            }
        }
        if (localAppData != null) {
            Optional<Path> direct = checkExe(localAppData.resolve("Phase"));
            if (direct.isPresent()) {
                return direct;
            }
            Optional<Path> programs = checkExe(localAppData.resolve("Programs").resolve("Phase"));
            if (programs.isPresent()) {
                return programs;
            }
        }
        return Optional.empty();
    }

    static String stripQuotes(String raw) {
        String s = raw.trim();
        while (s.length() >= 2 && s.startsWith("\"") && s.endsWith("\"")) {
            s = s.substring(1, s.length() - 1).trim();
        }
        if (s.startsWith("\"")) {
            s = s.substring(1).trim();
        }
        if (s.endsWith("\"")) {
            s = s.substring(0, s.length() - 1).trim();
        }
        return s;
    }

    private static Optional<Path> checkExe(String dirOrFile) {
        try {
            Path p = Path.of(dirOrFile);
            if (p.getFileName() != null && p.getFileName().toString().equalsIgnoreCase(LAN_EXE) && Files.isRegularFile(p)) {
                return Optional.of(p.toAbsolutePath().normalize());
            }
            return checkExe(p);
        } catch (InvalidPathException | SecurityException e) {
            return Optional.empty();
        }
    }

    private static Optional<Path> checkExe(Path dir) {
        try {
            Path exe = dir.resolve(LAN_EXE).toAbsolutePath().normalize();
            return Files.isRegularFile(exe) ? Optional.of(exe) : Optional.empty();
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }

    public static boolean isLanProcessName(String nameOrCommand) {
        if (nameOrCommand == null || nameOrCommand.isEmpty()) {
            return false;
        }
        String norm = nameOrCommand.replace('\\', '/');
        int slash = norm.lastIndexOf('/');
        String base = norm.substring(slash + 1).trim();
        return base.toLowerCase(Locale.ROOT).equals("phase.exe");
    }

    private static String registryInstallLocation() {
        try {
            if (Advapi32Util.registryValueExists(WinReg.HKEY_CURRENT_USER, UNINSTALL_KEY, "InstallLocation")) {
                return Advapi32Util.registryGetStringValue(WinReg.HKEY_CURRENT_USER, UNINSTALL_KEY, "InstallLocation");
            }
        } catch (Throwable ignored) {
            // Missing registry entry or restricted environment: fall back to LocalAppData paths.
        }
        return null;
    }

    /** Installed path of the Phase LAN desktop app on Windows. */
    public static Optional<Path> desktopExe() {
        if (!windows()) {
            return Optional.empty();
        }
        Path local = null;
        String env = System.getenv("LOCALAPPDATA");
        if (env != null && !env.isBlank()) {
            try {
                local = Path.of(env.trim());
            } catch (InvalidPathException ignored) {
                local = null;
            }
        }
        return resolveExe(registryInstallLocation(), local);
    }

    /** Cached state of the desktop app; schedules a refresh when stale. */
    public static Desktop desktop() {
        long now = System.currentTimeMillis();
        if (!checking && now - checkedAt > REFRESH_MS) {
            refresh();
        }
        return desktop;
    }

    public static void refresh() {
        if (checking) {
            return;
        }
        checking = true;
        CompletableFuture.runAsync(() -> {
            try {
                desktop = probe();
            } catch (RuntimeException e) {
                desktop = Desktop.UNKNOWN;
            } finally {
                checkedAt = System.currentTimeMillis();
                checking = false;
            }
        }, Util.ioPool());
    }

    private static boolean isProcessRunning() {
        try {
            WinNT.HANDLE snap = Kernel32.INSTANCE.CreateToolhelp32Snapshot(Tlhelp32.TH32CS_SNAPPROCESS, new WinDef.DWORD(0));
            if (snap != null && !WinBase.INVALID_HANDLE_VALUE.equals(snap)) {
                try {
                    Tlhelp32.PROCESSENTRY32 entry = new Tlhelp32.PROCESSENTRY32();
                    if (Kernel32.INSTANCE.Process32First(snap, entry)) {
                        do {
                            if (isLanProcessName(Native.toString(entry.szExeFile))) {
                                return true;
                            }
                        } while (Kernel32.INSTANCE.Process32Next(snap, entry));
                    }
                    return false;
                } finally {
                    Kernel32.INSTANCE.CloseHandle(snap);
                }
            }
        } catch (Throwable ignored) {
            // Fall back to ProcessHandle when Win32 snapshot is unavailable.
        }
        return ProcessHandle.allProcesses()
                .map(p -> p.info().command().orElse(""))
                .anyMatch(LanStatus::isLanProcessName);
    }

    private static Desktop probe() {
        if (!windows()) {
            return Desktop.UNSUPPORTED;
        }
        if (isProcessRunning()) {
            return Desktop.RUNNING;
        }
        return desktopExe().isPresent() ? Desktop.STOPPED : Desktop.NOT_INSTALLED;
    }

    /** Starts the installed Phase LAN app or brings its open window to the front. */
    public static boolean launchDesktop() {
        return launchDesktop(false);
    }

    /**
     * Only verified Phase.exe install locations are executed. {@code quiet} starts the app in the tray, as it starts
     * with Windows, so its window does not cover the game.
     */
    public static boolean launchDesktop(boolean quiet) {
        Optional<Path> exe = desktopExe();
        if (exe.isEmpty()) {
            return false;
        }
        try {
            ProcessBuilder builder = new ProcessBuilder(exe.get().toString()).directory(exe.get().getParent().toFile());
            if (quiet) {
                builder.command().add("--autostart");
            }
            builder.redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start();
            checkedAt = 0;
            return true;
        } catch (IOException e) {
            LOGGER.warn("Phase Core: Phase LAN did not start: {}", e.getMessage());
            return false;
        }
    }
}
