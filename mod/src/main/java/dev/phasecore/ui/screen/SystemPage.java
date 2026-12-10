package dev.phasecore.ui.screen;

/** Tiles of the System category of the Pult: settings of the client itself, not modules. */
public enum SystemPage {
    ACCENT("accent"),
    HUD_STYLE("hud_style"),
    SCALE("scale"),
    LANGUAGE("language"),
    SERVER("server");

    final String id;

    SystemPage(String id) {
        this.id = id;
    }

    public String nameKey() {
        return "phase-core.pult.page." + id;
    }

    /** One line for the tile. */
    public String descKey() {
        return nameKey() + ".desc";
    }

    /** What the page does, for the inspector. */
    public String longKey() {
        return nameKey() + ".long";
    }

    /** Extra words the search knows the page by. */
    public String wordsKey() {
        return nameKey() + ".words";
    }
}
