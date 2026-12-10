package dev.phasecore.module.preset;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Saved on/off states of modules. Built-in presets name every preset module ({@code ModuleIds.MODS}); a module
 * missing from a preset counts as off.
 */
public final class ModulePreset {
    private final String id;
    private final boolean builtIn;
    private final int number;
    private final Map<String, Boolean> states;

    ModulePreset(String id, boolean builtIn, int number, Map<String, Boolean> states) {
        this.id = id;
        this.builtIn = builtIn;
        this.number = number;
        this.states = Collections.unmodifiableMap(new LinkedHashMap<>(states));
    }

    public String id() {
        return id;
    }

    public boolean builtIn() {
        return builtIn;
    }

    /** Number of a preset the player saved before configs ("custom-2" is 2); 0 for built-ins. */
    public int number() {
        return number;
    }

    /** Translation key of a built-in's name. */
    public String nameKey() {
        return "phase-core.preset." + id;
    }

    public Map<String, Boolean> states() {
        return states;
    }

    public boolean stateOf(String moduleId) {
        return Boolean.TRUE.equals(states.get(moduleId));
    }
}
