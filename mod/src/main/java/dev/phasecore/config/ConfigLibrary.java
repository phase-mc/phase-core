package dev.phasecore.config;

import dev.phasecore.module.ModuleManager;
import dev.phasecore.module.preset.BuiltInConfigs;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * The configs of the Pult: the built-in ones, the player's files in {@code configs/}, and which one is loaded
 * ({@code activeConfig} of config.json). Loading, saving, updating, renaming, deleting and share codes go through here.
 * Free of game classes beyond the modules.
 */
public final class ConfigLibrary {
    /** The accent and the HUD style live in config.json and in the game's state; the caller owns them. */
    public interface Looks {
        String accent();

        String hudStyle();

        void setAccent(String id);

        void setHudStyle(String id);
    }

    private final ConfigStore store;
    private final ModuleManager modules;
    private final Looks looks;
    private final Supplier<PhaseConfig> data;
    private final Runnable markDirty;
    private final LongSupplier clock;
    private List<NamedConfig> user = List.of();
    private NamedConfig active;
    private String resolvedFor;

    public ConfigLibrary(ConfigStore store, ModuleManager modules, Looks looks, Supplier<PhaseConfig> data,
                         Runnable markDirty, LongSupplier clock) {
        this.store = store;
        this.modules = modules;
        this.looks = looks;
        this.data = data;
        this.markDirty = markDirty;
        this.clock = clock;
    }

    public ConfigStore store() {
        return store;
    }

    public List<NamedConfig> builtIns() {
        return BuiltInConfigs.all();
    }

    /** The player's configs as read by the last {@link #refresh}, newest first. */
    public List<NamedConfig> user() {
        return user;
    }

    /** Reads the folder again (the launcher may have changed it while the game ran). */
    public void refresh() {
        user = store.list();
        resolvedFor = null;
        resolve();
    }

    public String activeId() {
        return data.get().activeConfig;
    }

    /** The loaded config; empty for the player's own set, or when its file is gone. */
    public Optional<NamedConfig> active() {
        resolve();
        return Optional.ofNullable(active);
    }

    private void resolve() {
        String id = activeId();
        if (id.equals(resolvedFor)) {
            return;
        }
        resolvedFor = id;
        active = id.isEmpty() ? null : id.startsWith(NamedConfig.BUILT_IN_PREFIX)
                ? BuiltInConfigs.find(id).orElse(null) : store.read(id).orElse(null);
        if (active == null && !id.isEmpty()) {
            setActive("");
        }
    }

    private void setActive(String id) {
        if (!data.get().activeConfig.equals(id)) {
            data.get().activeConfig = id;
            markDirty.run();
        }
        resolvedFor = null;
    }

    /** Whether the live state no longer is what the loaded config names («изменён»). */
    public boolean modified() {
        return active().map(c -> !ConfigSets.matches(c, modules, looks.accent(), looks.hudStyle())).orElse(false);
    }

    /** The live state, to bring it back after a load (undo). */
    public NamedConfig liveState() {
        return ConfigSets.capture(modules, looks.accent(), looks.hudStyle());
    }

    /** Applies a config and marks it loaded. */
    public void load(NamedConfig config) {
        apply(config);
        setActive(config.id == null ? "" : config.id);
    }

    /** Brings a captured state back, with the config that was loaded then (undo of a load). */
    public void restore(NamedConfig state, String activeId) {
        apply(state);
        setActive(activeId == null ? "" : activeId);
    }

    private void apply(NamedConfig config) {
        ConfigSets.apply(config, modules);
        if (config.accent != null) {
            looks.setAccent(config.accent);
        }
        if (config.hudStyle != null) {
            looks.setHudStyle(config.hudStyle);
        }
    }

    /** Saves the live state as a new file and makes it the loaded config. */
    public NamedConfig saveAs(String name) throws IOException {
        NamedConfig c = liveState();
        c.name = name;
        NamedConfig saved = store.saveAs(c, clock.getAsLong());
        setActive(saved.id);
        refresh();
        return saved;
    }

    /** Whether the loaded config is the player's own file, which may be updated, renamed and deleted. */
    public boolean activeIsOwn() {
        return active().map(c -> !c.builtIn).orElse(false);
    }

    /** Writes the live state into the loaded config of the player. */
    public NamedConfig update() throws IOException {
        NamedConfig c = active().filter(a -> !a.builtIn).orElseThrow(() -> new IOException("no own config loaded"));
        NamedConfig saved = store.update(c.id, liveState(), clock.getAsLong());
        refresh();
        return saved;
    }

    public NamedConfig rename(String name) throws IOException {
        NamedConfig c = active().filter(a -> !a.builtIn).orElseThrow(() -> new IOException("no own config loaded"));
        NamedConfig saved = store.rename(c.id, name, clock.getAsLong());
        refresh();
        return saved;
    }

    /** Deletes a file of the player; the loaded one becomes the player's own set. */
    public boolean delete(String id) throws IOException {
        boolean gone = store.delete(id);
        if (id.equals(activeId())) {
            setActive("");
        }
        refresh();
        return gone;
    }

    /**
     * The share code of the loaded config as it is saved, or of the live state when none is loaded; {@code name} is the
     * name shown for it (built-in names are translated).
     */
    public String exportCode(String name) throws ShareCode.Invalid {
        NamedConfig c = active().map(NamedConfig::copy).orElseGet(this::liveState);
        String clean = NamedConfig.cleanName(name);
        c.name = clean.isEmpty() ? "Phase" : clean;
        return ShareCode.encode(c);
    }

    /** Reads a share code and keeps it as a new file of the player; the caller decides whether to load it. */
    public NamedConfig importCode(String code) throws ShareCode.Invalid, IOException {
        NamedConfig c = ShareCode.decode(code);
        NamedConfig saved = store.saveAs(c, clock.getAsLong());
        refresh();
        return saved;
    }
}
