package dev.phasecore.module;

/**
 * Categories of the Pult, in display order. Every module sits in exactly one of them; {@link #SYSTEM} holds no
 * modules, only the pages of the client itself (accent, HUD style, scale, language, server rules).
 */
public enum ModuleCategory {
    COMBAT("combat"),
    CHARACTER("character"),
    WORLD("world"),
    INTERFACE("interface"),
    UTILITIES("utilities"),
    SYSTEM("system");

    /** The category the Pult opens with when nothing is stored. */
    public static final ModuleCategory DEFAULT = COMBAT;

    private final String id;

    ModuleCategory(String id) {
        this.id = id;
    }

    public String id() {
        return id;
    }

    public String translationKey() {
        return "phase-core.category." + id;
    }

    /** A few words under the category title. */
    public String hintKey() {
        return "phase-core.category." + id + ".hint";
    }

    /** False for {@link #SYSTEM}: its tiles are pages, not modules. */
    public boolean holdsModules() {
        return this != SYSTEM;
    }

    /** Category by id; unknown, empty or missing ids give {@link #DEFAULT}. */
    public static ModuleCategory byId(String id) {
        for (ModuleCategory c : values()) {
            if (c.id.equals(id)) {
                return c;
            }
        }
        return DEFAULT;
    }

    public static boolean known(String id) {
        for (ModuleCategory c : values()) {
            if (c.id.equals(id)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Where the Pult opens for a config that still names the old pair of spaces: "visuals" opened with the
     * response section (now Combat), "mods" with the widgets (now Interface).
     */
    public static ModuleCategory fromSpace(String space) {
        return "visuals".equals(space) ? COMBAT : INTERFACE;
    }
}
