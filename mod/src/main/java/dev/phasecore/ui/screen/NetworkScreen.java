package dev.phasecore.ui.screen;

import dev.phasecore.ui.render.Gfx;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;
import net.minecraft.network.chat.Component;

/** In-game "Network / Phase LAN" screen, opened from the pause menu. */
public final class NetworkScreen extends FramedScreen {
    private final NetworkPanel panel;

    public NetworkScreen(Screen parent) {
        super(Component.translatable("phase-core.network.title"), parent);
        this.panel = new NetworkPanel(this, () -> minecraft.setScreen(new SelectWorldScreen(this)));
    }

    @Override
    protected void body(Gfx g, float x, float y, float w, float h) {
        panel.render(g, ui, x, y - 8, w, h);
    }
}
