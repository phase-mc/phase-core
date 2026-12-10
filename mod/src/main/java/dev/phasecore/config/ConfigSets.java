package dev.phasecore.config;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;
import dev.phasecore.module.Module;
import dev.phasecore.module.ModuleManager;
import dev.phasecore.module.setting.Setting;

import java.util.List;
import java.util.Map;

/**
 * Moves named configs in and out of the live modules. Loading takes only modules and settings this client knows, lets
 * every setting clamp its value to its own bounds and never touches personal values (own files, key bindings, values
 * kept in another file); capturing never writes them. Free of game classes beyond the modules.
 */
public final class ConfigSets {
    private ConfigSets() {
    }

    /** The live state as a config: every module, its non-personal settings, its HUD position, the accent and HUD style. */
    public static NamedConfig capture(ModuleManager modules, String accent, String hudStyle) {
        NamedConfig c = new NamedConfig();
        c.accent = accent;
        c.hudStyle = hudStyle;
        for (Module m : modules.all()) {
            NamedConfig.Entry e = new NamedConfig.Entry();
            e.enabled = m.isEnabled();
            for (Setting<?> s : m.settings()) {
                if (!s.personal()) {
                    e.settings.put(s.id(), s.toJson());
                }
            }
            List<? extends Positioned> hud = m.hudElements();
            if (!hud.isEmpty()) {
                e.hud = NamedConfig.Hud.of(hud.getFirst().position());
            }
            c.modules.put(m.id(), e);
        }
        return c;
    }

    /** Applies a config to the modules; the accent and HUD style are the caller's (they live in config.json). */
    public static void apply(NamedConfig config, ModuleManager modules) {
        for (Map.Entry<String, NamedConfig.Entry> me : config.modules.entrySet()) {
            Module m = modules.find(me.getKey()).orElse(null);
            if (m == null) {
                continue;
            }
            NamedConfig.Entry e = me.getValue();
            for (Setting<?> s : m.settings()) {
                JsonElement value = e.settings.get(s.id());
                if (value != null && !s.personal()) {
                    s.load(value);
                }
            }
            List<? extends Positioned> hud = m.hudElements();
            if (e.hud != null && !hud.isEmpty()) {
                hud.getFirst().setPosition(e.hud.position());
            }
            if (e.enabled != null) {
                m.setEnabled(e.enabled);
            }
        }
        Module.changed();
    }

    /** Whether the live state still is what the config names; what it does not name does not count. */
    public static boolean matches(NamedConfig config, ModuleManager modules, String accent, String hudStyle) {
        if (config.accent != null && !config.accent.equals(accent) || config.hudStyle != null && !config.hudStyle.equals(hudStyle)) {
            return false;
        }
        for (Map.Entry<String, NamedConfig.Entry> me : config.modules.entrySet()) {
            Module m = modules.find(me.getKey()).orElse(null);
            if (m == null) {
                continue;
            }
            NamedConfig.Entry e = me.getValue();
            if (e.enabled != null && m.isEnabled() != e.enabled) {
                return false;
            }
            if (!e.settings.isEmpty()) {
                for (Setting<?> s : m.settings()) {
                    JsonElement value = e.settings.get(s.id());
                    if (value != null && !s.personal() && !same(s.toJson(), s.normalized(value))) {
                        return false;
                    }
                }
            }
            List<? extends Positioned> hud = m.hudElements();
            if (e.hud != null && !hud.isEmpty() && !e.hud.same(NamedConfig.Hud.of(hud.getFirst().position()))) {
                return false;
            }
        }
        return true;
    }

    private static boolean same(JsonElement a, JsonElement b) {
        if (a instanceof JsonPrimitive x && b instanceof JsonPrimitive y && x.isNumber() && y.isNumber()) {
            return Math.abs(x.getAsDouble() - y.getAsDouble()) < 1e-3;
        }
        return a.equals(b);
    }
}
