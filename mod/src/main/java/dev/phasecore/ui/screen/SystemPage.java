package dev.phasecore.ui.screen;

import dev.phasecore.Support;

import java.util.Arrays;
import java.util.List;

/** Tiles of the System category of the Pult: settings of the client itself, not modules. */
public enum SystemPage {
    ACCENT("accent"),
    HUD_STYLE("hud_style"),
    SCALE("scale"),
    LANGUAGE("language"),
    SERVER("server"),
    SUPPORT("support");

    private static final List<SystemPage> SHOWN = shown(Support.READY);

    final String id;

    SystemPage(String id) {
        this.id = id;
    }

    /** The pages the Pult and its search show: «Support the author» only when its page can take a payment. */
    static List<SystemPage> shown() {
        return SHOWN;
    }

    static List<SystemPage> shown(boolean support) {
        return Arrays.stream(values()).filter(p -> support || p != SUPPORT).toList();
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
