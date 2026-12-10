package dev.phasecore.module;

import com.google.gson.JsonElement;
import dev.phasecore.module.setting.Setting;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * The last {@link #LIMIT} changes made in the Pult (switches, settings, resets, presets), newest on top. Undoing
 * goes through the normal setters, so modules react and the config is saved as after any other change.
 */
public final class UndoStack {
    public static final int LIMIT = 50;

    /** One change: what to show when it is undone, and how. */
    public record Entry(String label, Runnable undo) {
        public Entry {
            Objects.requireNonNull(undo);
        }
    }

    private final ArrayDeque<Entry> entries = new ArrayDeque<>();

    public void push(String label, Runnable undo) {
        if (entries.size() == LIMIT) {
            entries.removeFirst();
        }
        entries.addLast(new Entry(label == null ? "" : label, undo));
    }

    /** Before a switch flips: remembers its current state. */
    public void toggle(String label, Module module) {
        boolean before = module.isEnabled();
        push(label, () -> module.setEnabled(before));
    }

    /** Before a setting changes: remembers its current value. */
    public void setting(String label, Setting<?> setting) {
        JsonElement before = setting.toJson();
        push(label, () -> setting.load(before));
    }

    /** Before many settings change at once (a reset, a style): one step brings all of them back. */
    public void settings(String label, List<? extends Setting<?>> settings) {
        List<Setting<?>> list = new ArrayList<>(settings);
        List<JsonElement> before = new ArrayList<>(list.size());
        for (Setting<?> s : list) {
            before.add(s.toJson());
        }
        push(label, () -> {
            for (int i = 0; i < list.size(); i++) {
                list.get(i).load(before.get(i));
            }
        });
    }

    /** Before modules and their settings change together (a preset or a style). */
    public void snapshot(String label, List<Module> modules) {
        List<Module> list = List.copyOf(modules);
        boolean[] on = new boolean[list.size()];
        List<Setting<?>> settings = new ArrayList<>();
        List<JsonElement> values = new ArrayList<>();
        for (int i = 0; i < list.size(); i++) {
            Module m = list.get(i);
            on[i] = m.isEnabled();
            for (Setting<?> s : m.settings()) {
                settings.add(s);
                values.add(s.toJson());
            }
        }
        push(label, () -> {
            for (int i = 0; i < settings.size(); i++) {
                settings.get(i).load(values.get(i));
            }
            for (int i = 0; i < list.size(); i++) {
                list.get(i).setEnabled(on[i]);
            }
        });
    }

    /** Undoes the newest change; null when there is nothing to undo. */
    public Entry undo() {
        Entry e = entries.pollLast();
        if (e != null) {
            e.undo().run();
        }
        return e;
    }

    public int size() {
        return entries.size();
    }

    public boolean isEmpty() {
        return entries.isEmpty();
    }

    public void clear() {
        entries.clear();
    }
}
