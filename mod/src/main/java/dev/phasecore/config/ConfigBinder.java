package dev.phasecore.config;

import com.google.gson.JsonElement;
import dev.phasecore.module.Module;
import dev.phasecore.module.ModuleManager;
import dev.phasecore.module.setting.Setting;

import java.util.List;

/** Moves values between {@link PhaseConfig} and live modules; free of game classes so it is unit tested. */
public final class ConfigBinder {
    private ConfigBinder() {
    }

    public static void apply(PhaseConfig config, ModuleManager modules, List<? extends Positioned> positioned) {
        for (Module module : modules.all()) {
            ModuleState state = config.modules.get(module.id());
            module.setEnabled(state != null ? state.enabled : module.enabledByDefault());
            for (Setting<?> setting : module.settings()) {
                if (!setting.saved()) {
                    continue;
                }
                setting.reset();
                if (state != null) {
                    JsonElement raw = state.settings.get(setting.id());
                    if (raw != null) {
                        setting.fromJson(raw);
                    }
                }
            }
            if (module.toggleKey() != null) {
                module.toggleKey().reset();
                if (state != null && state.settings.get(module.toggleKey().id()) != null) {
                    module.toggleKey().fromJson(state.settings.get(module.toggleKey().id()));
                }
            }
        }
        for (Positioned element : positioned) {
            HudPosition position = config.hud.get(element.id());
            if (position != null) {
                element.setPosition(position.copy());
            } else {
                element.resetPosition();
            }
        }
    }

    /** Writes module states and HUD positions into {@code into}, keeping its other fields. */
    public static PhaseConfig capture(PhaseConfig into, ModuleManager modules, List<? extends Positioned> positioned) {
        into.modules.clear();
        for (Module module : modules.all()) {
            ModuleState state = new ModuleState(module.isEnabled());
            for (Setting<?> setting : module.settings()) {
                if (setting.saved()) {
                    state.settings.put(setting.id(), setting.toJson());
                }
            }
            if (module.toggleKey() != null && module.toggleKey().bound()) {
                state.settings.put(module.toggleKey().id(), module.toggleKey().toJson());
            }
            into.modules.put(module.id(), state);
        }
        into.hud.clear();
        for (Positioned element : positioned) {
            into.hud.put(element.id(), element.position().copy());
        }
        return into;
    }
}
