package dev.phasecore.module.setting;

import com.google.gson.JsonElement;
import dev.phasecore.policy.BlockReason;

import java.util.function.BooleanSupplier;

/** One user-editable value of a module, stored in config.json under the module's "settings". */
public abstract class Setting<T> {
    private final String id;
    private final T defaultValue;
    protected T value;
    private BooleanSupplier visibleWhen = () -> true;
    private Runnable onChange = () -> {
    };
    private BlockReason blocked;
    private boolean saved = true;

    protected Setting(String id, T defaultValue) {
        this.id = id;
        this.defaultValue = defaultValue;
        this.value = defaultValue;
    }

    public String id() {
        return id;
    }

    public String nameKey() {
        return "phase-core.setting." + id;
    }

    public T get() {
        return value;
    }

    public T defaultValue() {
        return defaultValue;
    }

    public void set(T newValue) {
        T clean = sanitize(newValue);
        if (clean == null || clean.equals(value)) {
            return;
        }
        value = clean;
        onChange.run();
    }

    public void reset() {
        set(defaultValue);
    }

    /** Shows the control only while {@code condition} holds, e.g. a sub-option of a toggle. */
    public Setting<T> visibleWhen(BooleanSupplier condition) {
        this.visibleWhen = condition;
        return this;
    }

    public boolean visible() {
        return visibleWhen.getAsBoolean();
    }

    /**
     * The value lives in another file than config.json (the mascot is kept in skin.json): configs and their switching
     * neither store nor load it.
     */
    public Setting<T> notSaved() {
        saved = false;
        return this;
    }

    /** False when config.json does not keep this value. */
    public boolean saved() {
        return saved;
    }

    /**
     * Personal values (own file names, key bindings, values kept in another file) never travel in a named config or a
     * share code, and loading one never touches them.
     */
    public boolean personal() {
        return !saved;
    }

    /** What this setting would hold after reading {@code element}; the current value stays as it is. */
    public JsonElement normalized(JsonElement element) {
        T before = value;
        fromJson(element);
        JsonElement out = toJson();
        value = before;
        return out;
    }

    /** Holds back this one part of a module (server rules, missing system call); the player's value stays as it is. */
    public void setBlocked(BlockReason reason) {
        blocked = reason;
    }

    /** Null when nothing holds the option back. */
    public BlockReason blocked() {
        return blocked;
    }

    public void onChange(Runnable listener) {
        this.onChange = listener;
    }

    /** Like {@link #fromJson}, but tells the module when the value changed (styles, undo). */
    public void load(JsonElement element) {
        T before = value;
        fromJson(element);
        if (!value.equals(before)) {
            onChange.run();
        }
    }

    /** Returns a valid value or null when the input cannot be used. */
    protected abstract T sanitize(T raw);

    public abstract JsonElement toJson();

    /** Reads a stored value; anything unusable leaves the current value. */
    public abstract void fromJson(JsonElement element);
}
