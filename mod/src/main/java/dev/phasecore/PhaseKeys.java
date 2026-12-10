package dev.phasecore;

import dev.phasecore.config.ConfigManager;
import dev.phasecore.config.PhaseConfig;
import dev.phasecore.config.StartDefaults;
import net.minecraft.client.option.GameOptions;
import net.minecraft.sound.SoundCategory;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import org.lwjgl.glfw.GLFW;

/** Key bindings of the client; they also appear in vanilla Controls. */
public final class PhaseKeys {
    public static final String CATEGORY = "key.categories.phase-core";
    public static final String SAVE_TOOLBAR_ID = "key.saveToolbarActivator";
    public static final String KEY_C = "key.keyboard.c";

    public static KeyBinding modules;
    public static KeyBinding zoom;
    public static KeyBinding freelook;
    public static KeyBinding lockSlot;

    private PhaseKeys() {
    }

    public static void register() {
        modules = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.phase-core.overlay", InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_RIGHT_SHIFT, CATEGORY));
        zoom = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.phase-core.zoom", InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_C, CATEGORY));
        freelook = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.phase-core.freelook", InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_LEFT_ALT, CATEGORY));
        lockSlot = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.phase-core.lock_slot", InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_B, CATEGORY));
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
    static void applyStartDefaults(MinecraftClient client, ConfigManager configManager) {
        if (configManager.data().startDefaultsApplied) {
            return;
        }
        GameOptions o = client.options;
        boolean rawSupported = InputUtil.isRawMouseMotionSupported();
        StartDefaults.Options options = new StartDefaults.Options() {
            @Override
            public double get(String key) {
                return switch (key) {
                    case StartDefaults.RAW_INPUT -> o.getRawMouseInput().getValue() ? 1 : 0;
                    case StartDefaults.AUTO_JUMP -> o.getAutoJump().getValue() ? 1 : 0;
                    case StartDefaults.BRIGHTNESS -> o.getGamma().getValue();
                    case StartDefaults.FOV -> o.getFov().getValue();
                    case StartDefaults.FOV_EFFECTS -> o.getFovEffectScale().getValue();
                    case StartDefaults.DAMAGE_TILT -> o.getDamageTiltStrength().getValue();
                    case StartDefaults.DISTORTION -> o.getDistortionEffectScale().getValue();
                    case StartDefaults.VSYNC -> o.getEnableVsync().getValue() ? 1 : 0;
                    case StartDefaults.MAX_FPS -> o.getMaxFps().getValue();
                    case StartDefaults.MUSIC -> o.getSoundVolumeOption(SoundCategory.MUSIC).getValue();
                    default -> throw new IllegalArgumentException(key);
                };
            }

            @Override
            public void set(String key, double v) {
                switch (key) {
                    case StartDefaults.RAW_INPUT -> o.getRawMouseInput().setValue(v > 0.5);
                    case StartDefaults.AUTO_JUMP -> o.getAutoJump().setValue(v > 0.5);
                    case StartDefaults.BRIGHTNESS -> o.getGamma().setValue(v);
                    case StartDefaults.FOV -> o.getFov().setValue((int) Math.round(v));
                    case StartDefaults.FOV_EFFECTS -> o.getFovEffectScale().setValue(v);
                    case StartDefaults.DAMAGE_TILT -> o.getDamageTiltStrength().setValue(v);
                    case StartDefaults.DISTORTION -> o.getDistortionEffectScale().setValue(v);
                    case StartDefaults.VSYNC -> o.getEnableVsync().setValue(v > 0.5);
                    case StartDefaults.MAX_FPS -> o.getMaxFps().setValue((int) Math.round(v));
                    case StartDefaults.MUSIC -> o.getSoundVolumeOption(SoundCategory.MUSIC).setValue(v);
                    default -> throw new IllegalArgumentException(key);
                }
            }

            @Override
            public boolean supported(String key) {
                return !StartDefaults.RAW_INPUT.equals(key) || rawSupported;
            }
        };
        if (!StartDefaults.apply(configManager.data(), configManager.freshProfile(), options).isEmpty()) {
            o.write();
        }
        configManager.save();
    }

    public static void applyInitialDefaults(MinecraftClient client, ConfigManager configManager) {
        if (client == null || client.options == null || configManager == null) {
            return;
        }
        if (!configManager.data().zoomConflictCleared) {
            KeyBinding target = null;
            for (KeyBinding b : client.options.allKeys) {
                if (SAVE_TOOLBAR_ID.equals(b.getTranslationKey())) {
                    target = b;
                    break;
                }
            }
            if (target == null) {
                configManager.data().zoomConflictCleared = true;
                configManager.save();
            } else {
                final KeyBinding saveToolbar = target;
                resolveInitialZoomConflict(
                        configManager.data(),
                        saveToolbar.getBoundKeyTranslationKey(),
                        () -> {
                            client.options.setKeyCode(saveToolbar, InputUtil.UNKNOWN_KEY);
                            KeyBinding.updateKeysByCode();
                            client.options.write();
                        },
                        configManager::save
                );
            }
        }
        applyStartDefaults(client, configManager);
        if (!configManager.data().rawInputInitialized) {
            boolean supported = InputUtil.isRawMouseMotionSupported();
            boolean current = client.options.getRawMouseInput().getValue();
            applyInitialRawInput(
                    configManager.data(),
                    supported,
                    current,
                    () -> {
                        client.options.getRawMouseInput().setValue(true);
                        client.options.write();
                    },
                    configManager::save
            );
        }
    }
}
