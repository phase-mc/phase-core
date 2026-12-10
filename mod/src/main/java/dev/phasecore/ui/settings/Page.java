package dev.phasecore.ui.settings;

import dev.phasecore.ui.render.Icons.Icon;

/** Sections of the settings screen, in navigation order. */
public enum Page {
    VIDEO("video", Icon.MONITOR, true),
    SHADERS("shaders", Icon.SUN, true),
    SOUND("sound", Icon.SPEAKER, true),
    CONTROLS("controls", Icon.KEY, true),
    SKIN("skin", Icon.PERSON, true),
    LANGUAGE("language", Icon.GLOBE, true),
    CHAT("chat", Icon.CHAT, true),
    PACKS("packs", Icon.LAYERS, true),
    GENERAL("general", Icon.SLIDERS, false),
    LOBBY("lobby", Icon.MOON, false),
    PAUSE("pause", Icon.PAUSE, false),
    SCREENS("screens", Icon.WINDOWS, false),
    MODULES("modules", Icon.HUD, false);

    public final String id;
    public final Icon icon;
    /** Minecraft options (true) or Phase Core preferences (false). */
    public final boolean game;

    Page(String id, Icon icon, boolean game) {
        this.id = id;
        this.icon = icon;
        this.game = game;
    }

    public String titleKey() {
        return "phase-core.settings.page." + id;
    }

    public String subtitleKey() {
        return "phase-core.settings.page." + id + ".sub";
    }

    /** Sub tabs of the page (only Video has them). */
    public String[] tabKeys() {
        return this == VIDEO ? new String[]{
                "phase-core.settings.video.tab.general",
                "phase-core.settings.video.tab.quality",
                "phase-core.settings.video.tab.performance",
                "phase-core.settings.video.tab.details"
        } : new String[0];
    }
}
