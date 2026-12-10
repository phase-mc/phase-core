package dev.phasecore.policy;

/** Why a module or one of its options rests although the player switched it on. */
public enum BlockReason {
    /** The server's rules forbid the feature (see servers.json). */
    SERVER("phase-core.blocked.server"),
    /** The server or world hides this information from the debug screen too. */
    HIDDEN_INFO("phase-core.blocked.hidden_info"),
    /** The feature needs a call only Windows has. */
    WINDOWS_ONLY("phase-core.blocked.windows_only");

    private final String key;

    BlockReason(String key) {
        this.key = key;
    }

    public String translationKey() {
        return key;
    }
}
