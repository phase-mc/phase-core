package dev.phasecore.ui.settings;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Groups key bindings by the key they are bound to. A key with two or more bindings is a conflict
 * (the game fires only one of them), unbound bindings are never in conflict.
 */
public final class BindConflicts {
    /** Translation key of an unbound binding. */
    public static final String UNBOUND = "key.keyboard.unknown";

    private final Map<String, List<Object>> byKey;

    private BindConflicts(Map<String, List<Object>> byKey) {
        this.byKey = byKey;
    }

    /**
     * @param keyOf the bound key of a binding as a stable id, e.g. {@code key.keyboard.q} or {@code key.mouse.left}
     */
    public static <T> BindConflicts of(List<T> bindings, Function<T, String> keyOf) {
        Map<String, List<Object>> map = new LinkedHashMap<>();
        for (T b : bindings) {
            String key = keyOf.apply(b);
            if (key == null || key.isEmpty() || key.equals(UNBOUND)) {
                continue;
            }
            map.computeIfAbsent(key, k -> new ArrayList<>()).add(b);
        }
        return new BindConflicts(map);
    }

    /** Bindings on a key, in the given order (empty when none). */
    @SuppressWarnings("unchecked")
    public <T> List<T> on(String key) {
        List<Object> list = byKey.get(key);
        return list == null ? Collections.emptyList() : (List<T>) Collections.unmodifiableList(list);
    }

    public boolean used(String key) {
        return byKey.containsKey(key);
    }

    public boolean conflict(String key) {
        List<Object> list = byKey.get(key);
        return list != null && list.size() > 1;
    }

    /** Keys with more than one binding, in first-seen order. */
    public List<String> conflictKeys() {
        List<String> out = new ArrayList<>();
        for (Map.Entry<String, List<Object>> e : byKey.entrySet()) {
            if (e.getValue().size() > 1) {
                out.add(e.getKey());
            }
        }
        return out;
    }

    public int conflictCount() {
        return conflictKeys().size();
    }
}
