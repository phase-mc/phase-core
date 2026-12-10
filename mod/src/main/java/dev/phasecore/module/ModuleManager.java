package dev.phasecore.module;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

public final class ModuleManager {
    private final Map<String, Module> modules = new LinkedHashMap<>();

    public <T extends Module> T register(T module) {
        if (modules.containsKey(module.id())) {
            throw new IllegalArgumentException("Duplicate module id: " + module.id());
        }
        modules.put(module.id(), module);
        return module;
    }

    public Optional<Module> find(String id) {
        return Optional.ofNullable(modules.get(id));
    }

    public List<Module> all() {
        return Collections.unmodifiableList(new ArrayList<>(modules.values()));
    }

    public List<Module> byCategory(ModuleCategory category) {
        List<Module> result = new ArrayList<>();
        for (Module module : modules.values()) {
            if (module.category() == category) {
                result.add(module);
            }
        }
        return result;
    }

    public int enabledCount(ModuleCategory category) {
        int n = 0;
        for (Module module : modules.values()) {
            if (module.category() == category && module.isEnabled()) {
                n++;
            }
        }
        return n;
    }

    public <T> List<T> ofType(Class<T> type) {
        List<T> result = new ArrayList<>();
        for (Module module : modules.values()) {
            if (type.isInstance(module)) {
                result.add(type.cast(module));
            }
        }
        return result;
    }

    public void setEnabled(String id, boolean enabled) {
        find(id).ifPresent(module -> module.setEnabled(enabled));
    }

    /** Current on/off state of every module, in registration order. */
    public Map<String, Boolean> states() {
        Map<String, Boolean> states = new LinkedHashMap<>();
        for (Module module : modules.values()) {
            states.put(module.id(), module.isEnabled());
        }
        return states;
    }

    /** Applies states; modules missing from the map keep their current state. */
    public void applyStates(Map<String, Boolean> states) {
        for (Map.Entry<String, Boolean> entry : states.entrySet()) {
            if (entry.getValue() != null) {
                setEnabled(entry.getKey(), entry.getValue());
            }
        }
    }

    /**
     * Case-insensitive search over display names and descriptions.
     * @param text resolves a module to its searchable text (translated name and description)
     */
    public List<Module> search(String query, ModuleCategory filter, Function<Module, String> text) {
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        List<Module> result = new ArrayList<>();
        for (Module module : modules.values()) {
            if (filter != null && module.category() != filter) {
                continue;
            }
            if (q.isEmpty() || text.apply(module).toLowerCase(Locale.ROOT).contains(q)
                    || module.id().replace('_', ' ').contains(q)) {
                result.add(module);
            }
        }
        return result;
    }

    /** Module whose toggle hotkey is {@code key}, toggled; returns the modules that changed. */
    public List<Module> handleToggleKey(int key) {
        List<Module> toggled = new ArrayList<>();
        for (Module module : modules.values()) {
            if (module.toggleKey() != null && module.toggleKey().bound() && module.toggleKey().key() == key) {
                module.toggle();
                toggled.add(module);
            }
        }
        return toggled;
    }
}
