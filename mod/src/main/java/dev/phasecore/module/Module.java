package dev.phasecore.module;

import dev.phasecore.hud.HudElement;
import dev.phasecore.module.setting.KeySetting;
import dev.phasecore.module.setting.Setting;
import dev.phasecore.policy.BlockReason;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** A client feature with an on/off state, settings and optional HUD elements. */
public abstract class Module {
    private static Runnable changeListener = () -> {
    };

    private final String id;
    private final ModuleCategory category;
    private final boolean enabledByDefault;
    private final List<Setting<?>> settings = new ArrayList<>();
    private final List<HudElement> hud = new ArrayList<>();
    private final KeySetting toggleKey;
    private boolean enabled;
    private BlockReason blocked;

    protected Module(String id, ModuleCategory category, boolean enabledByDefault) {
        this(id, category, enabledByDefault, true);
    }

    /** @param toggleable false for modules driven by their own action key (zoom, freelook) */
    protected Module(String id, ModuleCategory category, boolean enabledByDefault, boolean toggleable) {
        this.id = id;
        this.category = category;
        this.enabledByDefault = enabledByDefault;
        this.enabled = enabledByDefault;
        this.toggleKey = toggleable ? new KeySetting("toggle_key", KeySetting.NONE) : null;
        if (toggleKey != null) {
            toggleKey.onChange(() -> changeListener.run());
        }
    }

    /** Called whenever any module state changes; the config manager schedules a save. */
    public static void setChangeListener(Runnable listener) {
        changeListener = listener == null ? () -> {
        } : listener;
    }

    /** Tells the config manager that something worth saving changed. */
    public static void changed() {
        changeListener.run();
    }

    protected <S extends Setting<?>> S add(S setting) {
        for (Setting<?> existing : settings) {
            if (existing.id().equals(setting.id())) {
                throw new IllegalArgumentException("Duplicate setting " + setting.id() + " in " + id);
            }
        }
        settings.add(setting);
        setting.onChange(() -> {
            onSettingChanged(setting);
            changeListener.run();
        });
        return setting;
    }

    protected <E extends HudElement> E hud(E element) {
        hud.add(element);
        return element;
    }

    public String id() {
        return id;
    }

    public String nameKey() {
        return "phase-core.module." + id;
    }

    /** One line for the tile in the Pult. */
    public String descKey() {
        return "phase-core.module." + id + ".desc";
    }

    /** What the module does and where it is limited, for the inspector of the Pult. */
    public String longKey() {
        return "phase-core.module." + id + ".long";
    }

    public ModuleCategory category() {
        return category;
    }

    public boolean enabledByDefault() {
        return enabledByDefault;
    }

    /** The player's choice: shown by the switch and saved in the config and presets. */
    public boolean isEnabled() {
        return enabled;
    }

    /** Whether the module works now: switched on and not blocked. Everything that runs in game reads this. */
    public boolean isActive() {
        return enabled && blocked == null;
    }

    /** Why the module rests in this world; null when nothing holds it back. */
    public BlockReason blocked() {
        return blocked;
    }

    /** Blocks or frees the module for this world. The player's switch and settings stay as they are. */
    public void setBlocked(BlockReason reason) {
        boolean before = isActive();
        blocked = reason;
        activeChanged(before);
    }

    private void activeChanged(boolean before) {
        if (isActive() == before) {
            return;
        }
        if (before) {
            onDisable();
        } else {
            onEnable();
        }
    }

    public void setEnabled(boolean value) {
        if (enabled == value) {
            return;
        }
        boolean before = isActive();
        enabled = value;
        activeChanged(before);
        changeListener.run();
    }

    public void toggle() {
        setEnabled(!enabled);
    }

    public List<Setting<?>> settings() {
        return Collections.unmodifiableList(settings);
    }

    public List<HudElement> hudElements() {
        return Collections.unmodifiableList(hud);
    }

    /** Toggle hotkey stored in config; null when the module has its own action key. */
    public KeySetting toggleKey() {
        return toggleKey;
    }

    public boolean hasSettings() {
        return !settings.isEmpty() || toggleKey != null || !hud.isEmpty();
    }

    /** The module starts working (switched on, or no longer blocked). */
    protected void onEnable() {
    }

    /** The module stops working (switched off, or blocked by the server). */
    protected void onDisable() {
    }

    protected void onSettingChanged(Setting<?> setting) {
    }
}
