package dev.phasecore.config;

import dev.phasecore.module.ModuleManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntFunction;
import java.util.function.Supplier;

/** Owns config.json: loads it into modules and saves it a moment after something changed. */
public final class ConfigManager {
    private static final Logger LOGGER = LoggerFactory.getLogger("phase-core");
    private static final int SAVE_DELAY_TICKS = 30;

    private final Path file;
    private final ModuleManager modules;
    private final Supplier<List<? extends Positioned>> positioned;
    private final ConfigStore configs;
    private PhaseConfig config = new PhaseConfig();
    private int dirtyTicks = -1;
    private boolean loading;
    /** True when this profile had no Phase config before this launch. */
    private boolean fresh;

    public ConfigManager(Path configDir, ModuleManager modules, Supplier<List<? extends Positioned>> positioned) {
        this.file = configDir.resolve("config.json");
        this.modules = modules;
        this.positioned = positioned;
        this.configs = new ConfigStore(configDir.resolve("configs"));
    }

    public void load() {
        loading = true;
        try {
            fresh = !java.nio.file.Files.isRegularFile(file);
            config = ConfigIO.read(file);
            ConfigBinder.apply(config, modules, positioned.get());
        } finally {
            loading = false;
        }
        dirtyTicks = -1;
    }

    /**
     * Schema 10: the presets saved in config.json move into {@code configs/}, once. A failed write keeps them here, so
     * the move runs again next time. Saves at once when something moved.
     */
    public void movePresets(IntFunction<String> name, long now) {
        if (config.presets == null || config.presets.isEmpty()) {
            return;
        }
        try {
            int moved = PresetMigration.run(config.presets, configs, name, now);
            config.presets = new ArrayList<>();
            LOGGER.info("Phase Core: moved {} saved presets into {}", moved, configs.dir());
            save();
        } catch (IOException e) {
            LOGGER.warn("Phase Core: could not move the saved presets into {}: {}", configs.dir(), e.getMessage());
        }
    }

    /** Schema 10: config.json forgets the friends once friends.json holds them. */
    public void friendsMoved() {
        if (config.friends != null && !config.friends.isEmpty()) {
            config.friends = new ArrayList<>();
            save();
        }
    }

    public ConfigStore configs() {
        return configs;
    }

    public boolean freshProfile() {
        return fresh;
    }

    /** UI preferences that live next to the modules. */
    public PhaseConfig data() {
        return config;
    }

    public void markDirty() {
        if (!loading) {
            dirtyTicks = SAVE_DELAY_TICKS;
        }
    }

    /** Called every client tick; writes the file once things settle. */
    public void tick() {
        if (dirtyTicks > 0 && --dirtyTicks == 0) {
            save();
        }
    }

    public void save() {
        dirtyTicks = -1;
        ConfigBinder.capture(config, modules, positioned.get());
        try {
            ConfigIO.write(file, config);
        } catch (IOException e) {
            LOGGER.error("Failed to save config to {}", file, e);
        }
    }

    /** Saves now if a save is pending (screen close, game exit). */
    public void flush() {
        if (dirtyTicks > 0) {
            save();
        }
    }
}
