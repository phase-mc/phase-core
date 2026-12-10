package dev.phasecore.engine;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Isolated runtime bridge to the shader pipeline mod when installed in the profile, with safe
 * filesystem scanning and empty-state fallbacks when absent.
 */
public final class ShaderEngine {
    private static final Logger LOGGER = LoggerFactory.getLogger("phase-core");

    public record ApplyResult(boolean ok, String error) {
    }

    private static volatile IrisBridge bridge;
    private static volatile boolean checked;

    private ShaderEngine() {
    }

    private static IrisBridge bridge() {
        if (!checked) {
            synchronized (ShaderEngine.class) {
                if (!checked) {
                    bridge = GraphicsEngine.modLoaded("iris") ? IrisBridge.tryCreate() : null;
                    checked = true;
                }
            }
        }
        return bridge;
    }

    public static boolean available() {
        return bridge() != null;
    }

    public static Path shaderpacksDir(Path gameDir) {
        IrisBridge b = bridge();
        if (b != null) {
            Path p = b.shaderpacksDir();
            if (p != null) {
                return p;
            }
        }
        if (gameDir != null) {
            return gameDir.resolve("shaderpacks");
        }
        try {
            return FabricLoader.getInstance().getGameDir().resolve("shaderpacks");
        } catch (Throwable ignored) {
            return Path.of("shaderpacks");
        }
    }

    /** Ensures {@code shaderpacks/} exists on disk before opening it in the OS file manager. */
    public static Path ensureShaderpacksDir(Path gameDir) {
        Path dir = shaderpacksDir(gameDir);
        try {
            Files.createDirectories(dir);
        } catch (IOException ignored) {
        }
        return dir;
    }

    /**
     * Scans a directory for valid shaderpacks: {@code .zip} archives and folders containing a
     * {@code shaders/} directory, sorted case-insensitively.
     */
    public static List<String> scanShaderpacksDir(Path dir) {
        if (dir == null || !Files.isDirectory(dir)) {
            return List.of();
        }
        List<String> out = new ArrayList<>();
        try (Stream<Path> entries = Files.list(dir)) {
            for (Path entry : entries.toList()) {
                Path fileName = entry.getFileName();
                if (fileName == null) {
                    continue;
                }
                String name = fileName.toString();
                if (name.startsWith(".") || name.toLowerCase(Locale.ROOT).endsWith(".disabled")) {
                    continue;
                }
                if (Files.isRegularFile(entry) && name.toLowerCase(Locale.ROOT).endsWith(".zip")) {
                    out.add(name);
                } else if (Files.isDirectory(entry) && Files.isDirectory(entry.resolve("shaders"))) {
                    out.add(name);
                }
            }
        } catch (IOException ignored) {
            return List.of();
        }
        out.sort(Comparator.comparing(s -> s.toLowerCase(Locale.ROOT)));
        return List.copyOf(out);
    }

    public static List<String> listPacks(Path gameDir) {
        IrisBridge b = bridge();
        if (b != null) {
            List<String> fromEngine = b.enumeratePacks();
            if (fromEngine != null) {
                return fromEngine;
            }
        }
        return scanShaderpacksDir(shaderpacksDir(gameDir));
    }

    public static boolean areShadersEnabled() {
        IrisBridge b = bridge();
        return b != null && b.areShadersEnabled();
    }

    public static String currentPackName() {
        IrisBridge b = bridge();
        return b != null ? b.currentPackName() : "";
    }

    public static boolean hasActivePack() {
        IrisBridge b = bridge();
        return b != null && b.hasActivePack();
    }

    public static ApplyResult apply(boolean enabled, String packName) {
        IrisBridge b = bridge();
        if (b == null) {
            return new ApplyResult(false, null);
        }
        return b.apply(enabled, packName);
    }

    public static boolean openPackSettings(MinecraftClient mc, Screen parent) {
        IrisBridge b = bridge();
        return b != null && mc != null && b.openPackSettings(mc, parent);
    }

    /** Pretty display title of a shaderpack filename without stripping version info. */
    public static String cleanDisplayName(String fileName) {
        if (fileName == null || fileName.isBlank()) {
            return "";
        }
        return fileName.toLowerCase(Locale.ROOT).endsWith(".zip")
                ? fileName.substring(0, fileName.length() - 4)
                : fileName;
    }

    // ---- reflection bridge ----------------------------------------------------------------------

    private static final class IrisBridge {
        private final Method getIrisConfig;
        private final Method getShaderpacksDirectory;
        private final Method getShaderpacksDirectoryManager;
        private final Method enumeratePacks;
        private final Method getCurrentPack;
        private final Method getCurrentPackName;
        private final Method isFallback;
        private final Method getStoredError;
        private final Method reload;
        private final Method getShaderPackName;
        private final Method setShaderPackName;
        private final Method areShadersEnabled;
        private final Method setShadersEnabled;
        private final Method saveConfig;

        private IrisBridge(Method getIrisConfig, Method getShaderpacksDirectory, Method getShaderpacksDirectoryManager,
                           Method enumeratePacks, Method getCurrentPack, Method getCurrentPackName, Method isFallback,
                           Method getStoredError, Method reload, Method getShaderPackName, Method setShaderPackName,
                           Method areShadersEnabled, Method setShadersEnabled, Method saveConfig) {
            this.getIrisConfig = getIrisConfig;
            this.getShaderpacksDirectory = getShaderpacksDirectory;
            this.getShaderpacksDirectoryManager = getShaderpacksDirectoryManager;
            this.enumeratePacks = enumeratePacks;
            this.getCurrentPack = getCurrentPack;
            this.getCurrentPackName = getCurrentPackName;
            this.isFallback = isFallback;
            this.getStoredError = getStoredError;
            this.reload = reload;
            this.getShaderPackName = getShaderPackName;
            this.setShaderPackName = setShaderPackName;
            this.areShadersEnabled = areShadersEnabled;
            this.setShadersEnabled = setShadersEnabled;
            this.saveConfig = saveConfig;
        }

        static IrisBridge tryCreate() {
            try {
                Class<?> irisCls = Class.forName("net.irisshaders.iris.Iris");
                Class<?> cfgCls = Class.forName("net.irisshaders.iris.config.IrisConfig");
                Class<?> mgrCls = Class.forName("net.irisshaders.iris.shaderpack.discovery.ShaderpackDirectoryManager");
                return new IrisBridge(
                        irisCls.getMethod("getIrisConfig"),
                        irisCls.getMethod("getShaderpacksDirectory"),
                        irisCls.getMethod("getShaderpacksDirectoryManager"),
                        mgrCls.getMethod("enumerate"),
                        irisCls.getMethod("getCurrentPack"),
                        irisCls.getMethod("getCurrentPackName"),
                        irisCls.getMethod("isFallback"),
                        irisCls.getMethod("getStoredError"),
                        irisCls.getMethod("reload"),
                        cfgCls.getMethod("getShaderPackName"),
                        cfgCls.getMethod("setShaderPackName", String.class),
                        cfgCls.getMethod("areShadersEnabled"),
                        cfgCls.getMethod("setShadersEnabled", boolean.class),
                        cfgCls.getMethod("save")
                );
            } catch (Throwable e) {
                LOGGER.warn("Phase Core: shader adapter fallback: {}", e.toString());
                return null;
            }
        }

        Path shaderpacksDir() {
            try {
                return (Path) getShaderpacksDirectory.invoke(null);
            } catch (Throwable e) {
                return null;
            }
        }

        @SuppressWarnings("unchecked")
        List<String> enumeratePacks() {
            try {
                Object mgr = getShaderpacksDirectoryManager.invoke(null);
                if (mgr == null) {
                    return null;
                }
                List<String> raw = (List<String>) enumeratePacks.invoke(mgr);
                if (raw == null) {
                    return null;
                }
                List<String> out = new ArrayList<>();
                for (String s : raw) {
                    if (s != null && !s.isBlank()) {
                        out.add(s);
                    }
                }
                out.sort(Comparator.comparing(s -> s.toLowerCase(Locale.ROOT)));
                return List.copyOf(out);
            } catch (Throwable e) {
                return null;
            }
        }

        boolean areShadersEnabled() {
            try {
                Object cfg = getIrisConfig.invoke(null);
                return cfg != null && (boolean) areShadersEnabled.invoke(cfg);
            } catch (Throwable e) {
                return false;
            }
        }

        String currentPackName() {
            try {
                Object cfg = getIrisConfig.invoke(null);
                if (cfg != null) {
                    Optional<?> opt = (Optional<?>) getShaderPackName.invoke(cfg);
                    if (opt != null && opt.isPresent()) {
                        return normalizeName(String.valueOf(opt.get()));
                    }
                }
                Object live = getCurrentPackName.invoke(null);
                return live != null ? normalizeName(String.valueOf(live)) : "";
            } catch (Throwable e) {
                return "";
            }
        }

        private static String normalizeName(String s) {
            if (s == null) {
                return "";
            }
            String trimmed = s.trim();
            if (trimmed.equalsIgnoreCase("(off)") || trimmed.equalsIgnoreCase("<none>") || trimmed.equalsIgnoreCase("off")) {
                return "";
            }
            return trimmed;
        }

        boolean hasActivePack() {
            try {
                Optional<?> pack = (Optional<?>) getCurrentPack.invoke(null);
                boolean fb = (boolean) isFallback.invoke(null);
                return pack != null && pack.isPresent() && !fb;
            } catch (Throwable e) {
                return false;
            }
        }

        ApplyResult apply(boolean enabled, String packName) {
            try {
                Object cfg = getIrisConfig.invoke(null);
                if (cfg == null) {
                    return new ApplyResult(false, null);
                }
                String safeName = packName == null ? "" : packName.trim();
                boolean realEnable = enabled && !safeName.isEmpty();
                setShaderPackName.invoke(cfg, safeName);
                setShadersEnabled.invoke(cfg, realEnable);
                saveConfig.invoke(cfg);
                reload.invoke(null);
                if (realEnable) {
                    Optional<?> err = (Optional<?>) getStoredError.invoke(null);
                    if (err != null && err.isPresent()) {
                        Object val = err.get();
                        String msg = val instanceof Throwable t ? t.getMessage() : String.valueOf(val);
                        return new ApplyResult(false, msg);
                    }
                }
                return new ApplyResult(true, null);
            } catch (Throwable e) {
                LOGGER.warn("Phase Core: shader reload error: {}", e.toString());
                return new ApplyResult(false, e.getMessage());
            }
        }

        boolean openPackSettings(MinecraftClient mc, Screen parent) {
            try {
                Class<?> screenCls = Class.forName("net.irisshaders.iris.gui.screen.ShaderPackScreen");
                Constructor<?> ctor = screenCls.getConstructor(Screen.class);
                Screen screen = (Screen) ctor.newInstance(parent);
                if (hasActivePack()) {
                    try {
                        Field optOpen = screenCls.getDeclaredField("optionMenuOpen");
                        optOpen.setAccessible(true);
                        optOpen.setBoolean(screen, true);
                    } catch (Throwable ignored) {
                        // Opens on the main shader screen if the internal field name changes.
                    }
                }
                mc.setScreen(screen);
                return true;
            } catch (Throwable ignored) {
            }
            try {
                Class<?> apiCls = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
                Object api = apiCls.getMethod("getInstance").invoke(null);
                Object screen = apiCls.getMethod("openMainIrisScreenObj", Object.class).invoke(api, parent);
                if (screen instanceof Screen sc) {
                    mc.setScreen(sc);
                    return true;
                }
            } catch (Throwable e) {
                LOGGER.warn("Phase Core: could not open shader pack options: {}", e.toString());
            }
            return false;
        }
    }
}
