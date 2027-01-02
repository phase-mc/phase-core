package dev.phasecore;

import com.mojang.blaze3d.platform.InputConstants;
import dev.phasecore.compat.Keys;
import dev.phasecore.config.ConfigManager;
import dev.phasecore.config.PhaseConfig;
import dev.phasecore.config.StartDefaults;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
import net.minecraft.sounds.SoundSource;
import org.lwjgl.glfw.GLFW;

/** Key bindings of the client; they also appear in vanilla Controls. */
public final class PhaseKeys {
    public static final String SAVE_TOOLBAR_ID = "key.saveToolbarActivator";
    public static final String KEY_C = "key.keyboard.c";

    public static KeyMapping modules;
    public static KeyMapping zoom;
    public static KeyMapping freelook;
    public static KeyMapping lockSlot;
    public static KeyMapping waypoint;
    public static KeyMapping chests;
    public static KeyMapping clip;

    private PhaseKeys() {
    }

    public static void register() {
        modules = KeyBindingHelper.registerKeyBinding(Keys.create("key.phase-core.overlay", GLFW.GLFW_KEY_RIGHT_SHIFT));
        zoom = KeyBindingHelper.registerKeyBinding(Keys.create("key.phase-core.zoom", GLFW.GLFW_KEY_C));
        freelook = KeyBindingHelper.registerKeyBinding(Keys.create("key.phase-core.freelook", GLFW.GLFW_KEY_LEFT_ALT));
        lockSlot = KeyBindingHelper.registerKeyBinding(Keys.create("key.phase-core.lock_slot", GLFW.GLFW_KEY_B));
        waypoint = KeyBindingHelper.registerKeyBinding(Keys.create("key.phase-core.waypoint", GLFW.GLFW_KEY_N));
        chests = KeyBindingHelper.registerKeyBinding(Keys.create("key.phase-core.chests", GLFW.GLFW_KEY_J));
        clip = KeyBindingHelper.registerKeyBinding(Keys.create("key.phase-core.clip", GLFW.GLFW_KEY_F9));
    }

    /**
     * One-time claim of physical key C for Zoom: unbinds vanilla {@code key.saveToolbarActivator} when it is
     * still on {@code key.keyboard.c}, then records the flag in {@link PhaseConfig} so manual rebinds later stick.
     */
    public static boolean resolveInitialZoomConflict(PhaseConfig config, String currentSaveToolbarKey,
                                                     Runnable unbindSaveToolbar, Runnable saveConfig) {
        if (config == null || config.zoomConflictCleared) {
            return false;
        }
        config.zoomConflictCleared = true;
        boolean cleared = false;
        if (KEY_C.equals(currentSaveToolbarKey)) {
            unbindSaveToolbar.run();
            cleared = true;
        }
        saveConfig.run();
        return cleared;
    }

    /**
     * One-time default enabling of Raw Input on first launch: turns Raw Input on when supported and not yet
     * initialized, then records the flag in {@link PhaseConfig} so manual choices later are never overwritten.
     */
    public static boolean applyInitialRawInput(PhaseConfig config, boolean rawSupported, boolean currentValue,
                                               Runnable enableRawInput, Runnable saveConfig) {
        if (config == null || config.rawInputInitialized) {
            return false;
        }
        config.rawInputInitialized = true;
        boolean enabled = false;
        if (rawSupported && !currentValue) {
            enableRawInput.run();
            enabled = true;
        }
        saveConfig.run();
        return enabled;
    }

    /** The one-time comfortable defaults of {@link StartDefaults} on the real game options. */
    static void applyStartDefaults(Minecraft client, ConfigManager configManager) {
        if (configManager.data().startDefaultsApplied) {
            return;
        }
        Options o = client.options;
        OptionInstance<Boolean> raw = Keys.rawMouse(o);
        boolean rawSupported = raw != null;
        StartDefaults.Options options = new StartDefaults.Options() {
            @Override
            public double get(String key) {
                return switch (key) {
                    case StartDefaults.RAW_INPUT -> raw == null || raw.get() ? 1 : 0;
                    case StartDefaults.AUTO_JUMP -> o.autoJump().get() ? 1 : 0;
                    case StartDefaults.BRIGHTNESS -> o.gamma().get();
                    case StartDefaults.FOV -> o.fov().get();
                    case StartDefaults.FOV_EFFECTS -> o.fovEffectScale().get();
                    case StartDefaults.DAMAGE_TILT -> o.damageTiltStrength().get();
                    case StartDefaults.DISTORTION -> o.screenEffectScale().get();
                    case StartDefaults.VSYNC -> o.enableVsync().get() ? 1 : 0;
                    case StartDefaults.MAX_FPS -> o.framerateLimit().get();
                    case StartDefaults.MUSIC -> o.getSoundSourceOptionInstance(SoundSource.MUSIC).get();
                    default -> throw new IllegalArgumentException(key);
                };
            }

            @Override
            public void set(String key, double v) {
                switch (key) {
                    case StartDefaults.RAW_INPUT -> {
                        if (raw != null) {
                            raw.set(v > 0.5);
                        }
                    }
                    case StartDefaults.AUTO_JUMP -> o.autoJump().set(v > 0.5);
                    case StartDefaults.BRIGHTNESS -> o.gamma().set(v);
                    case StartDefaults.FOV -> o.fov().set((int) Math.round(v));
                    case StartDefaults.FOV_EFFECTS -> o.fovEffectScale().set(v);
                    case StartDefaults.DAMAGE_TILT -> o.damageTiltStrength().set(v);
                    case StartDefaults.DISTORTION -> o.screenEffectScale().set(v);
                    case StartDefaults.VSYNC -> o.enableVsync().set(v > 0.5);
                    case StartDefaults.MAX_FPS -> o.framerateLimit().set((int) Math.round(v));
                    case StartDefaults.MUSIC -> o.getSoundSourceOptionInstance(SoundSource.MUSIC).set(v);
                    default -> throw new IllegalArgumentException(key);
                }
            }

            @Override
            public boolean supported(String key) {
                return !StartDefaults.RAW_INPUT.equals(key) || rawSupported;
            }
        };
        if (!StartDefaults.apply(configManager.data(), configManager.freshProfile(), options).isEmpty()) {
            o.save();
        }
        configManager.save();
    }

    public static void applyInitialDefaults(Minecraft client, ConfigManager configManager) {
        if (client == null || client.options == null || configManager == null) {
            return;
        }
        if (!configManager.data().zoomConflictCleared) {
            KeyMapping target = null;
            for (KeyMapping b : client.options.keyMappings) {
                if (SAVE_TOOLBAR_ID.equals(b.getName())) {
                    target = b;
                    break;
                }
            }
            if (target == null) {
                configManager.data().zoomConflictCleared = true;
                configManager.save();
            } else {
                final KeyMapping saveToolbar = target;
                resolveInitialZoomConflict(
                        configManager.data(),
                        saveToolbar.saveString(),
                        () -> {
                            Keys.bind(saveToolbar, InputConstants.UNKNOWN);
                            KeyMapping.resetMapping();
                            client.options.save();
                        },
                        configManager::save
                );
            }
        }
        applyStartDefaults(client, configManager);
        if (!configManager.data().rawInputInitialized) {
            OptionInstance<Boolean> raw = Keys.rawMouse(client.options);
            boolean supported = raw != null;
            boolean current = raw == null || raw.get();
            applyInitialRawInput(
                    configManager.data(),
                    supported,
                    current,
                    () -> {
                        raw.set(true);
                        client.options.save();
                    },
                    configManager::save
            );
        }
    }
}
