package dev.phasecore.module;

import net.minecraft.client.gui.screens.Screen;

/** A module that can also be set up with the mouse, on a screen of its own. */
public interface Editable {
    /** Name of the row that opens the screen. */
    String editorKey();

    /** Whether the screen has something to show now (the hands exist only in a world). */
    boolean editorReady();

    Screen editor(Screen parent);
}
